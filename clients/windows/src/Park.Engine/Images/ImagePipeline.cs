using System.Security.Cryptography;
using System.Text;
using Park.Core.Configuration;
using Park.Core.Models;
using Park.Engine.Network;

namespace Park.Engine.Images;

/// <summary>
/// Image download, AES-CBC decryption, format magic verification, source-partitioned disk cache,
/// and strip-unscrambling helper aligned with SOURCE_API.md.
/// </summary>
public sealed class ImagePipeline
{
    public const int MaxImageBytes = 20 * 1024 * 1024;

    private readonly ParkHttpService _http;
    private readonly SemaphoreSlim _disk = new(1, 1);
    private long _generation;

    public ImagePipeline(ParkHttpService http)
    {
        _http = http;
    }

    public static bool NeedsComicPageTransform(ChapterPage page) =>
        page.Transform is { Type: "unscramble-strips", Segments: > 1 };

    public async Task<byte[]> FetchComicPageAsync(SourceManifest? source, ChapterPage page, CancellationToken ct,
        Func<int, CancellationToken, Task<ChapterPage>>? resolve = null)
    {
        bool lazy = string.IsNullOrWhiteSpace(page.Url);
        if (lazy && (page.Token is null || resolve is null)) throw new InvalidDataException();
        int attempts = lazy ? 2 : 1;
        for (int retry = 0; retry < attempts; retry++)
        {
            ct.ThrowIfCancellationRequested();
            try
            {
                var actual = lazy ? await resolve!(retry, ct).ConfigureAwait(false) : page;
                if (!Uri.TryCreate(actual.Url, UriKind.Absolute, out var primary)) throw new InvalidDataException();
                var urls = new[] { primary.AbsoluteUri }.Concat(actual.Fallbacks).Distinct(StringComparer.Ordinal).ToArray();
                for (int i = 0; i < urls.Length; i++)
                {
                    ct.ThrowIfCancellationRequested();
                    try
                    {
                        if (!Uri.TryCreate(urls[i], UriKind.Absolute, out var next) || next.Scheme != Uri.UriSchemeHttps || next.UserInfo.Length != 0)
                            throw new SourceError("BLOCKED", "无效的图片地址");
                        bool anonymous = source is null || !PublicAddressValidator.HostInDomains(next.IdnHost, source.Domains) ||
                            !StringComparer.OrdinalIgnoreCase.Equals(primary.GetLeftPart(UriPartial.Authority), next.GetLeftPart(UriPartial.Authority));
                        var bytes = await FetchImageBytesAsync(source, urls[i], actual.Headers, ct, anonymous).ConfigureAwait(false);
                        return NeedsComicPageTransform(actual)
                            ? await ComicPageImage.PrepareAsync(bytes, actual.Transform!.Segments, ct).ConfigureAwait(false)
                            : bytes;
                    }
                    catch (Exception e) when (i + 1 < urls.Length && Retryable(e) && !ct.IsCancellationRequested) { }
                }
            }
            catch (Exception e) when (retry + 1 < attempts && Retryable(e) && !ct.IsCancellationRequested) { }
        }
        throw new InvalidDataException();
    }

    private static bool Retryable(Exception error) => error is HttpRequestException or IOException or
        SourceError { Code: "NETWORK" or "TIMEOUT" or "HTTP" or "PARSE" };

    public async Task<byte[]> FetchImageBytesAsync(
        SourceManifest? source,
        string url,
        IReadOnlyDictionary<string, string>? extraHeaders = null,
        CancellationToken ct = default, bool anonymous = false)
    {
        if (!Uri.TryCreate(url, UriKind.Absolute, out var uri) || uri.Scheme != Uri.UriSchemeHttps)
            throw new SourceError("CONFIG", "无效的图片地址");

        var partition = source?.Key ?? "_public";
        var decryptSpec = source?.ImageDecrypt;
        var cacheIdentity = $"{partition}|{url}|{decryptSpec?.Type}:{decryptSpec?.Key}:{decryptSpec?.Iv}";
        if (anonymous) cacheIdentity = "anonymous|" + cacheIdentity;
        return await FetchCachedAsync(partition, cacheIdentity, async () =>
        {
            var headers = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase);
            if (source is not null)
            {
                foreach (var (k, v) in source.ImageHeaders) headers[k] = v;
            }
            if (extraHeaders is not null)
            {
                foreach (var (k, v) in extraHeaders) headers[k] = v;
            }

            if (anonymous) headers.Clear(); // 外部页及跨源备用地址均不转发插件或会话头。
            var raw = await _http.DownloadBytesValidatedAsync(uri, headers, MaxImageBytes, ct).ConfigureAwait(false);
            return ProcessImagePayload(raw, decryptSpec);
        }, ct).ConfigureAwait(false);
    }

    internal async Task<byte[]> FetchCachedAsync(string partition, string cacheIdentity, Func<Task<byte[]>> load,
        CancellationToken ct, bool refresh = false)
    {
        var cacheHash = Convert.ToHexStringLower(SHA256.HashData(Encoding.UTF8.GetBytes(cacheIdentity)));
        var cacheFile = Path.Combine(AppPaths.CacheDir, "images", partition, $"{cacheHash}.img");

        long generation;
        await _disk.WaitAsync(ct).ConfigureAwait(false);
        try
        {
            generation = _generation;
            if (!refresh && File.Exists(cacheFile))
            {
                var cached = await File.ReadAllBytesAsync(cacheFile, ct).ConfigureAwait(false);
                if (IsSupportedImageMagic(cached)) return cached;
                try { File.Delete(cacheFile); } catch (IOException) { }
            }
        }
        finally { _disk.Release(); }

        var decoded = await load().ConfigureAwait(false);

        await _disk.WaitAsync(ct).ConfigureAwait(false);
        try
        {
            if (generation == _generation)
                await AppPaths.WriteFileAtomicAsync(cacheFile, decoded, ct).ConfigureAwait(false);
        }
        catch
        {
            // Disk cache failure never blocks image rendering
        }

        finally { _disk.Release(); }
        return decoded;
    }

    public async Task ClearCacheAsync()
    {
        await _disk.WaitAsync().ConfigureAwait(false);
        try
        {
            _generation++;
            await Task.Run(() =>
            {
                var root = new DirectoryInfo(Path.Combine(AppPaths.CacheDir, "images"));
                if (!root.Exists) return;
                if (root.Attributes.HasFlag(FileAttributes.ReparsePoint) || root.Parent!.Attributes.HasFlag(FileAttributes.ReparsePoint))
                    throw new IOException();
                foreach (var partition in root.EnumerateDirectories())
                {
                    if (partition.Attributes.HasFlag(FileAttributes.ReparsePoint)) continue;
                    foreach (var file in partition.EnumerateFiles("*.img"))
                    {
                        var key = Path.GetFileNameWithoutExtension(file.Name);
                        if (key.Length == 64 && key.All(char.IsAsciiHexDigit) && !file.Attributes.HasFlag(FileAttributes.ReparsePoint))
                            file.Delete();
                    }
                }
            }).ConfigureAwait(false);
        }
        finally { _disk.Release(); }
    }

    public static byte[] ProcessImagePayload(byte[] raw, ImageDecryptSpec? decryptSpec)
    {
        if (IsSupportedImageMagic(raw))
            return raw;

        if (decryptSpec is not null && string.Equals(decryptSpec.Type, "aes-cbc", StringComparison.OrdinalIgnoreCase))
        {
            var keyBytes = Encoding.UTF8.GetBytes(decryptSpec.Key);
            var ivBytes = Encoding.UTF8.GetBytes(decryptSpec.Iv);
            if (keyBytes.Length is not (16 or 24 or 32) || ivBytes.Length != 16)
                throw new SourceError("CONFIG", "图片解密配置无效");

            byte[] plain;
            try
            {
                using var aes = Aes.Create();
                aes.Key = keyBytes;
                aes.IV = ivBytes;
                aes.Mode = CipherMode.CBC;
                aes.Padding = PaddingMode.PKCS7;
                using var dec = aes.CreateDecryptor();
                plain = dec.TransformFinalBlock(raw, 0, raw.Length);
            }
            catch (CryptographicException)
            {
                throw new SourceError("PARSE", "图片解密失败");
            }

            if (IsSupportedImageMagic(plain))
                return plain;
        }

        throw new SourceError("PARSE", "响应不是有效的图片格式");
    }

    public static bool IsSupportedImageMagic(ReadOnlySpan<byte> bytes)
    {
        if (bytes.Length < 12) return false;
        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if (bytes[0] == 0x89 && bytes[1] == 0x50 && bytes[2] == 0x4E && bytes[3] == 0x47) return true;
        // JPEG: FF D8 FF
        if (bytes[0] == 0xFF && bytes[1] == 0xD8 && bytes[2] == 0xFF) return true;
        // GIF: GIF87a / GIF89a
        if (bytes[0] == (byte)'G' && bytes[1] == (byte)'I' && bytes[2] == (byte)'F' && bytes[3] == (byte)'8') return true;
        // WebP: RIFF....WEBP
        if (bytes[0] == (byte)'R' && bytes[1] == (byte)'I' && bytes[2] == (byte)'F' && bytes[3] == (byte)'F' &&
            bytes[8] == (byte)'W' && bytes[9] == (byte)'E' && bytes[10] == (byte)'B' && bytes[11] == (byte)'P') return true;
        // BMP: BM
        if (bytes[0] == (byte)'B' && bytes[1] == (byte)'M') return true;
        // AVIF / HEIF: ....ftyp
        if (bytes[4] == (byte)'f' && bytes[5] == (byte)'t' && bytes[6] == (byte)'y' && bytes[7] == (byte)'p') return true;
        return false;
    }

    /// <summary>
    /// Unscrambles BGRA8 pixel buffer vertically sliced into N reversed horizontal strips (e.g. JMComic unscramble-strips).
    /// </summary>
    public static byte[] UnscrambleBgraStrips(ReadOnlySpan<byte> sourcePixels, int width, int height, int segments)
        => ComicPageImage.Reorder(sourcePixels, width, height, segments, CancellationToken.None);
}