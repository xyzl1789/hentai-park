import Foundation
import Network
import WebKit

public enum SiteWindowCookies {
  public static func headers(_ cookies: [HTTPCookie], host: String, url: URL) -> [String] {
    var rows = [String]()
    let formatter = DateFormatter()
    formatter.locale = Locale(identifier: "en_US_POSIX")
    formatter.timeZone = TimeZone(secondsFromGMT: 0)
    formatter.dateFormat = "EEE, dd MMM yyyy HH:mm:ss 'GMT'"
    for cookie in cookies {
      let domain = cookie.domain.lowercased()
      guard domain == host || domain == "." + host else { continue }
      let path = url.path.isEmpty ? "/" : url.path
      guard path == cookie.path || path.hasPrefix(cookie.path.hasSuffix("/") ? cookie.path : cookie.path + "/") else { continue }
      var fields = ["\(cookie.name)=\(cookie.value)", "Path=" + cookie.path]
      if domain.hasPrefix(".") { fields.append("Domain=" + domain) }
      if cookie.isSecure { fields.append("Secure") }
      if cookie.isHTTPOnly { fields.append("HttpOnly") }
      if let expires = cookie.expiresDate { fields.append("Expires=" + formatter.string(from: expires)) }
      if let sameSite = cookie.properties?[HTTPCookiePropertyKey(rawValue: "SameSite")] as? String {
        fields.append("SameSite=" + sameSite)
      }
      rows.append(fields.joined(separator: "; "))
    }
    return rows
  }
}

/// UniFFI invokes the synchronous callback on a worker thread. WebKit stays on the main actor.
final class AppleSourceBrowser: SourceBrowser, @unchecked Sendable {
  private final class Reply: @unchecked Sendable {
    let ready = DispatchSemaphore(value: 0)
    var value = #"{"error":"NETWORK"}"#
    func send(_ response: String) {
      value = response
      ready.signal()
    }
  }

  private struct Session: Hashable {
    let source: String
    let id: String
  }

  @MainActor private var pages: [String: BrowserPage] = [:]
  @MainActor private var idle: [Session: BrowserPage] = [:]
  @MainActor private var mediaPages: [Session: BrowserPage] = [:]
  @MainActor private var cancelled: Set<String> = []
  @MainActor private var closed: Set<Session> = []
  private let slots = DispatchSemaphore(value: 3)
  private let proxy: URL?

  init?(proxy address: String) {
    let raw = address.trimmingCharacters(in: .whitespacesAndNewlines)
    if raw.isEmpty { proxy = nil; return }
    guard #available(iOS 17.0, macOS 14.0, *),
          let url = URL(string: raw.contains("://") ? raw : "http://" + raw),
          let scheme = url.scheme?.lowercased(), ["http", "https"].contains(scheme),
          url.host != nil, url.user == nil, url.password == nil,
          (1...65535).contains(url.port ?? 80) else { return nil }
    proxy = url
  }

  func request(source: String, payload: String) -> String {
    guard let input = try? JSONSerialization.jsonObject(with: Data(payload.utf8)) as? [String: Any]
    else { return #"{"error":"CONFIG"}"# }
    if let id = input["cancelRequest"] as? String {
      DispatchQueue.main.async { self.cancel(id) }
      return "{}"
    }
    if let id = input["closeSession"] as? String {
      DispatchQueue.main.async { self.close(Session(source: source, id: id)) }
      return "{}"
    }
    guard !Thread.isMainThread, let id = input["requestId"] as? String,
          let origin = input["origin"] as? String, let url = URL(string: origin),
          let domains = (input["documentDomains"] ?? input["domains"]) as? [String]
    else { return #"{"error":"CONFIG"}"# }
    guard url.scheme == "https", url.port == nil || url.port == 443,
          url.user == nil, url.password == nil, url.query == nil, url.fragment == nil,
          url.path.isEmpty || url.path == "/", let host = url.host?.lowercased(),
          domains.contains(where: { domain in
            let name = domain.lowercased()
            return !name.isEmpty && (host == name || host.hasSuffix("." + name))
          }) else { return #"{"error":"BLOCKED"}"# }
    let deadline = DispatchTime.now() + 35
    guard slots.wait(timeout: deadline) == .success else { return #"{"error":"TIMEOUT"}"# }
    defer { slots.signal() }
    let reply = Reply()
    let session = (input["mediaSession"] as? String).map { Session(source: source, id: $0) }
    let reusable = session == nil && input["documentDomains"] == nil &&
      input["allowDocument"] as? Bool != false && input["redirect"] as? String != "error"
    let key = Session(source: source, id: origin)
    DispatchQueue.main.async {
      if self.cancelled.remove(id) != nil || session.map({ self.closed.contains($0) }) == true {
        reply.send(#"{"error":"CANCELLED"}"#)
        return
      }
      let page: BrowserPage
      if let session, let existing = self.mediaPages[session], !existing.closed {
        guard existing.origin == url && existing.domains == domains else {
          reply.send(#"{"error":"BLOCKED"}"#)
          return
        }
        page = existing
      } else {
        let previous = reusable ? self.idle.removeValue(forKey: key) : nil
        if let previous, previous.canReuse(input, domains: domains) {
          page = previous
        } else {
          previous?.close(#"{"error":"CANCELLED"}"#)
          page = BrowserPage(origin: url, domains: domains, media: session != nil, proxy: self.proxy)
        }
        if let session { self.mediaPages[session] = page }
        page.start(input: input)
      }
      self.pages[id] = page
      page.enqueue(id: id, payload: payload) { [weak self, weak page] value in
        if let self, let page, reusable, page.reusable, self.idle.count < 3,
           self.idle[key] == nil {
          self.idle[key] = page
          DispatchQueue.main.asyncAfter(deadline: .now() + 30) { [weak self, weak page] in
            if let page, self?.idle[key] === page { self?.idle.removeValue(forKey: key) }
          }
        }
        self?.pages.removeValue(forKey: id)
        if let session, let page, page.closed, self?.mediaPages[session] === page {
          self?.mediaPages.removeValue(forKey: session)
        }
        reply.send(value)
      }
    }
    guard reply.ready.wait(timeout: deadline) == .success else {
      DispatchQueue.main.async { self.cancel(id) }
      return #"{"error":"TIMEOUT"}"#
    }
    return reply.value
  }

  @MainActor private func cancel(_ id: String) {
    if let page = pages[id] { page.cancel(id); return }
    cancelled.insert(id)
    DispatchQueue.main.asyncAfter(deadline: .now() + 60) { self.cancelled.remove(id) }
  }

  @MainActor private func close(_ session: Session) {
    closed.insert(session)
    mediaPages.removeValue(forKey: session)?.close(#"{"error":"CANCELLED"}"#)
    DispatchQueue.main.asyncAfter(deadline: .now() + 60) { self.closed.remove(session) }
  }
}

@MainActor private final class BrowserPage: NSObject, WKNavigationDelegate {
  struct Job {
    let id: String
    let payload: String
    let completion: (String) -> Void
  }
  let origin: URL
  let domains: [String]
  private let media: Bool
  private let view: WKWebView
  private var queue: [Job] = []
  private var current: Job?
  private var ready = false
  private(set) var closed = false
  private var status = 200
  private var syncSession = false
  private var documentURL: URL?
  private var generation = 0
  private var seed: [[String: String]] = []
  private(set) var reusable = false
  private var bootstrapURL: URL { origin.appendingPathComponent("robots.txt") }

  func canReuse(_ input: [String: Any], domains: [String]) -> Bool {
    reusable && !closed && !view.isLoading && domains == self.domains &&
      input["resetContext"] as? Bool != true && view.customUserAgent == input["userAgent"] as? String &&
      seed == (input["cookies"] as? [[String: String]] ?? [])
  }

  init(origin: URL, domains: [String], media: Bool, proxy: URL?) {
    let configuration = WKWebViewConfiguration()
    configuration.websiteDataStore = .nonPersistent()
    if #available(iOS 17.0, macOS 14.0, *), let proxy, let host = proxy.host {
      let secure = proxy.scheme?.lowercased() == "https"
      let port = NWEndpoint.Port(rawValue: UInt16(proxy.port ?? (secure ? 443 : 80)))!
      let endpoint = NWEndpoint.hostPort(host: NWEndpoint.Host(host), port: port)
      configuration.websiteDataStore.proxyConfigurations = [
        ProxyConfiguration(httpCONNECTProxy: endpoint, tlsOptions: secure ? NWProtocolTLS.Options() : nil)
      ]
    }
    view = WKWebView(frame: .zero, configuration: configuration)
    self.origin = origin
    self.domains = domains
    self.media = media
    super.init()
    view.navigationDelegate = self
  }

  func start(input: [String: Any]) {
    ready = false
    reusable = false
    documentURL = nil
    status = 200
    syncSession = !media && input["documentDomains"] == nil &&
      input["credentials"] as? String != "omit" && input["allowDocument"] as? Bool != false
    view.customUserAgent = input["userAgent"] as? String
    if media {
      view.load(URLRequest(url: bootstrapURL, timeoutInterval: 15))
      return
    }
    let headers = input["headers"] as? [String: String] ?? [:]
    if syncSession, input["method"] as? String == "GET",
       input["redirect"] as? String != "error", input["responseType"] as? String != "base64",
       input["body"] == nil || input["body"] is NSNull,
       headers.isEmpty || (headers.count == 1 && headers["accept"]?.lowercased().contains("text/html") == true),
       let address = input["url"] as? String, let url = URL(string: address),
       url.scheme == "https", url.host == origin.host, url.user == nil, url.password == nil,
       (url.port ?? 443) == (origin.port ?? 443) {
      documentURL = url
    }
    let rows = input["cookies"] as? [[String: String]] ?? []
    seed = rows
    Task { @MainActor in
      for row in rows {
        guard !closed, let address = row["url"], let url = URL(string: address),
              url.scheme == "https", let header = row["header"] else { continue }
        for cookie in HTTPCookie.cookies(withResponseHeaderFields: ["Set-Cookie": header], for: url) {
          await view.configuration.websiteDataStore.httpCookieStore.setCookie(cookie)
        }
      }
      guard !closed else { return }
      if let url = documentURL {
        var request = URLRequest(url: url)
        request.setValue(headers["accept"], forHTTPHeaderField: "Accept")
        view.load(request)
      } else {
        view.loadHTMLString("<!doctype html><body></body>", baseURL: origin)
      }
    }
  }

  func enqueue(id: String, payload: String, completion: @escaping (String) -> Void) {
    guard !closed else { completion(#"{"error":"CANCELLED"}"#); return }
    queue.append(Job(id: id, payload: payload, completion: completion))
    runNext()
  }

  func cancel(_ id: String) {
    if let index = queue.firstIndex(where: { $0.id == id }) {
      let job = queue.remove(at: index)
      if queue.isEmpty && current == nil && !ready { close(#"{"error":"CANCELLED"}"#) }
      job.completion(#"{"error":"CANCELLED"}"#)
    } else if current?.id == id {
      view.evaluateJavaScript("globalThis.controller?.abort()", in: nil, in: .defaultClient) { _ in }
      complete(id, #"{"error":"CANCELLED"}"#)
    }
  }

  func close(_ response: String) {
    guard !closed else { return }
    closed = true
    view.navigationDelegate = nil
    view.stopLoading()
    let pending = queue
    queue.removeAll()
    let job = current
    current = nil
    job?.completion(response)
    for queued in pending { queued.completion(response) }
  }

  private func complete(_ id: String, _ response: String) {
    guard let job = current, job.id == id else { return }
    current = nil
    job.completion(response)
    runNext()
  }

  private func runNext() {
    guard ready, !closed, current == nil, !queue.isEmpty else { return }
    let job = queue.removeFirst()
    current = job
    view.callAsyncJavaScript(Self.script, arguments: ["payload": job.payload],
                             in: nil, in: .defaultClient) { [weak self] result in
      guard let self, self.current?.id == job.id else { return }
      let raw = (try? result.get() as? String) ?? #"{"error":"NETWORK"}"#
      if self.syncSession {
        self.finishRead(job.id, raw)
      } else {
        self.complete(job.id, raw)
      }
    }
  }

  private func finishRead(_ id: String, _ raw: String) {
    guard var value = try? JSONSerialization.jsonObject(with: Data(raw.utf8)) as? [String: Any],
          let status = value["status"] as? Int, (200..<300).contains(status),
          value["confirmationRequired"] as? Bool != true,
          let address = value["url"] as? String, let url = URL(string: address),
          url.scheme == "https", url.user == nil, url.password == nil,
          let host = url.host?.lowercased(), host == origin.host?.lowercased(),
          (url.port ?? 443) == (origin.port ?? 443) else { complete(id, raw); return }
    Task { @MainActor in
      let jar = view.configuration.websiteDataStore.httpCookieStore
      let cookies: [HTTPCookie] = await withCheckedContinuation { done in
        jar.getAllCookies { done.resume(returning: $0) }
      }
      guard !closed, current?.id == id else { return }
      let agent = try? await view.evaluateJavaScript("navigator.userAgent", in: nil, in: .defaultClient)
      guard !closed, current?.id == id else { return }
      value["cookies"] = SiteWindowCookies.headers(cookies, host: host, url: url)
      value["userAgent"] = agent as? String
      reusable = true
      let encoded = try? JSONSerialization.data(withJSONObject: value)
      complete(id, encoded.map { String(decoding: $0, as: UTF8.self) } ?? raw)
    }
  }

  private func allowed(_ url: URL?) -> Bool {
    guard let url else { return false }
    if !media && documentURL == nil { return url == origin || url.absoluteString == "about:blank" }
    guard url.scheme == "https", url.port == nil || url.port == 443,
          url.user == nil, url.password == nil, let host = url.host?.lowercased() else { return false }
    if !media { return host == origin.host?.lowercased() }
    return domains.contains { domain in
      let name = domain.lowercased()
      return !name.isEmpty && (host == name || host.hasSuffix("." + name))
    }
  }

  func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction,
               decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
    guard action.targetFrame?.isMainFrame == true else { decisionHandler(.cancel); return }
    guard !closed, allowed(action.request.url) else {
      decisionHandler(.cancel)
      close(#"{"error":"BLOCKED"}"#)
      return
    }
    decisionHandler(.allow)
  }

  func webView(_ webView: WKWebView, decidePolicyFor response: WKNavigationResponse,
               decisionHandler: @escaping (WKNavigationResponsePolicy) -> Void) {
    guard !closed, response.isForMainFrame, allowed(response.response.url) else {
      decisionHandler(.cancel)
      close(#"{"error":"BLOCKED"}"#)
      return
    }
    status = (response.response as? HTTPURLResponse)?.statusCode ?? 200
    decisionHandler(.allow)
  }

  func webView(_ webView: WKWebView, didStartProvisionalNavigation navigation: WKNavigation!) {
    generation += 1
    ready = false
    status = 200
    if let job = current { complete(job.id, #"{"error":"CONNECTION"}"#) }
  }

  func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
    guard !closed else { return }
    guard allowed(webView.url) else { close(#"{"error":"BLOCKED"}"#); return }
    if documentURL != nil, let job = queue.first {
      let version = generation
      let script = #"""
        if (document.contentType !== 'text/html') return null;
        const html = document.documentElement?.outerHTML || '';
        const selector = JSON.parse(payload).confirmation?.selector;
        let confirmationRequired = false;
        try { confirmationRequired = Boolean(selector && document.querySelector(selector)); }
        catch { return JSON.stringify({error:'CONFIG'}); }
        const bytes = new TextEncoder().encode(html);
        if (bytes.length > 16777216) return JSON.stringify({error:'LIMIT'});
        const chunks = [];
        for (let i = 0; i < bytes.length; i += 32768)
          chunks.push(String.fromCharCode(...bytes.subarray(i, i + 32768)));
        return JSON.stringify({status, url:location.href, confirmationRequired,
          headers:{'content-type':'text/html; charset=utf-8'},bodyBase64:btoa(chunks.join(''))});
        """#
      webView.callAsyncJavaScript(script, arguments: ["status": status, "payload": job.payload],
                                  in: nil, in: .defaultClient) { [weak self] result in
        guard let self, !self.closed, self.generation == version, self.queue.first?.id == job.id else { return }
        if let raw = try? result.get() as? String {
          self.current = self.queue.removeFirst()
          self.finishRead(job.id, raw)
        } else {
          self.ready = true
          self.runNext()
        }
      }
      return
    }
    guard media else { ready = true; runNext(); return }
    let version = generation
    let missingBootstrap = status == 404 && webView.url == bootstrapURL
    let inspect = #"""
      const html = document.documentElement?.outerHTML || '';
      if (status === 403 && /cf-error-details/i.test(html) &&
          /you have been blocked|why have i been blocked|error(?:\s+code)?[\s:]*10(?:0[69]|20)\b/i.test(html.replace(/<[^>]+>/g, ' '))) return 'blocked';
      if (document.querySelector('#challenge-form,#cf-challenge-running') ||
          /^(?:Just a moment(?:\.{3}|…)?\s*$|Attention Required!?\s*\|\s*Cloudflare\b)/i.test(document.title.trim()) ||
          /_cf_chl_opt\s*=/i.test(html)) return 'confirm';
      return status < 400 && html.length > 0 ? 'ready' : 'error';
      """#
    webView.callAsyncJavaScript(inspect, arguments: ["status": missingBootstrap ? 200 : status],
                                in: nil, in: .defaultClient) { [weak self] result in
      guard let self, !self.closed, version == self.generation else { return }
      let state = try? result.get() as? String
      if state == "confirm" || state == "blocked" || (self.status >= 400 && !missingBootstrap) {
        self.rejectDocument(blocked: state == "blocked", confirmation: state == "confirm")
        return
      }
      guard state == "ready" else { self.close(#"{"error":"BLOCKED"}"#); return }
      DispatchQueue.main.asyncAfter(deadline: .now() + 0.5) { [weak self] in
        guard let self, !self.closed, version == self.generation, !self.view.isLoading else { return }
        self.ready = true
        self.runNext()
      }
    }
  }

  private func rejectDocument(blocked: Bool, confirmation: Bool) {
    let pending = queue
    queue.removeAll()
    close(#"{"error":"BLOCKED"}"#)
    for job in pending {
      guard let input = try? JSONSerialization.jsonObject(with: Data(job.payload.utf8)) as? [String: Any],
            let target = input["url"] as? String else { job.completion(#"{"error":"CONFIG"}"#); continue }
      let response: [String: Any] = ["url": target, "status": status,
        "firewallBlocked": blocked, "confirmationRequired": confirmation, "bodyBase64": ""]
      let bytes = try? JSONSerialization.data(withJSONObject: response)
      job.completion(bytes.map { String(decoding: $0, as: UTF8.self) } ?? #"{"error":"BLOCKED"}"#)
    }
  }

  func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) {
    close(#"{"error":"CONNECTION"}"#)
  }

  func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!,
               withError error: Error) {
    close(#"{"error":"CONNECTION"}"#)
  }

  func webViewWebContentProcessDidTerminate(_ webView: WKWebView) {
    close(#"{"error":"NETWORK"}"#)
  }

  private static let script = #"""
    const p = JSON.parse(payload);
    const controller = globalThis.controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), p.timeoutMs || 30000);
    try {
      const redirect = p.redirect === 'error' ? 'manual' : 'follow';
      const r = await fetch(p.url, {
        method: p.method, headers: p.headers, body: p.body ?? undefined,
        credentials: p.credentials || 'include', redirect,
        signal: controller.signal
      });
      if (redirect === 'manual' &&
          (r.type === 'opaqueredirect' || [301,302,303,307,308].includes(r.status))) {
        return JSON.stringify({error:'BLOCKED'});
      }
      const reader = r.body?.getReader();
      const chunks = [];
      let size = 0;
      while (reader) {
        const {done, value} = await reader.read();
        if (done) break;
        size += value.length;
        if (size > (p.maxBytes || 16777216)) {
          await reader.cancel();
          return JSON.stringify({error:'LIMIT'});
        }
        for (let i=0; i<value.length; i+=32768)
          chunks.push(String.fromCharCode(...value.subarray(i, i+32768)));
      }
      const body = chunks.join('');
      if (r.status === 403 && /cf-error-details/i.test(body) &&
          /you have been blocked|why have i been blocked|error(?:\s+code)?[\s:]*10(?:0[69]|20)\b/i.test(body.replace(/<[^>]+>/g, ' '))) {
        return JSON.stringify({status:403, url:r.url, headers:{}, bodyBase64:'', firewallBlocked:true});
      }
      const contentType = r.headers.get('content-type') || '';
      const html = /^text\/html\b/i.test(contentType);
      const selector = p.confirmation?.selector;
      let confirmationRequired = false;
      if (html && selector && body.length <= 2097152) {
        const charset = /(?:^|;)\s*charset\s*=\s*["']?([^;"'\s]+)/i.exec(contentType)?.[1];
        let decoder;
        try { decoder = new TextDecoder(charset); }
        catch { decoder = new TextDecoder(); }
        const text = decoder.decode(Uint8Array.from(body, ch => ch.charCodeAt(0)));
        try {
          confirmationRequired = Boolean(new DOMParser().parseFromString(text, 'text/html').querySelector(selector));
        } catch { return JSON.stringify({error:'CONFIG'}); }
      }
      return JSON.stringify({status:r.status, url:r.url, headers:Object.fromEntries(r.headers),
        bodyBase64:btoa(body), confirmationRequired});
    } catch (error) {
      return JSON.stringify({error:error.name === 'AbortError' ? 'RECEIVE_TIMEOUT' : 'NETWORK'});
    } finally { clearTimeout(timer); }
    """#
}
