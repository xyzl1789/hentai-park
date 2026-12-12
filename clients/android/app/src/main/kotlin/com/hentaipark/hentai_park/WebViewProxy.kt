package com.hentaipark.hentai_park

import android.os.Looper
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import java.net.URI
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal object WebViewProxy {
    private val lock = Any()
    private val executor = Executors.newSingleThreadExecutor()
    private var activeProxy: String? = ""

    fun apply(proxy: String): Boolean {
        val normalized = proxy.trim()
        synchronized(lock) {
            if (activeProxy == normalized) return true
            if (Looper.myLooper() == Looper.getMainLooper() ||
                !WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) return false
            val done = CompletableFuture<Void>()
            val controller = ProxyController.getInstance()
            try {
                if (normalized.isEmpty()) {
                    controller.clearProxyOverride(executor) { done.complete(null) }
                } else {
                    val uri = URI(if ("://" in normalized) normalized else "http://$normalized")
                    val scheme = uri.scheme?.lowercase() ?: return false
                    val host = uri.host ?: return false
                    val port = if (uri.port != -1) uri.port else if (scheme == "https") 443 else 80
                    if (scheme !in setOf("http", "https") || port !in 1..65535) return false
                    val config = ProxyConfig.Builder()
                        .addProxyRule("$scheme://$host:$port")
                        .addBypassRule("localhost")
                        .addBypassRule("127.0.0.1")
                        .addBypassRule("[::1]")
                        .build()
                    controller.setProxyOverride(config, executor) { done.complete(null) }
                }
                done.get(2, TimeUnit.SECONDS)
                activeProxy = normalized
                return true
            } catch (error: Exception) {
                if (error is InterruptedException) Thread.currentThread().interrupt()
                activeProxy = null
                return false
            }
        }
    }
}
