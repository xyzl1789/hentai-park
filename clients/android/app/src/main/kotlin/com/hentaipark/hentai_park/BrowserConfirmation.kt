package com.hentaipark.hentai_park

import android.os.Handler
import android.os.SystemClock
import android.webkit.WebView
import androidx.webkit.CookieManagerCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject

internal fun hasRequiredConfirmationCookies(view: WebView, url: String, conf: JSONObject): Boolean {
    val required = conf.optJSONArray("requiredCookies") ?: return false
    if (required.length() == 0) return false
    if (!WebViewFeature.isFeatureSupported(WebViewFeature.GET_COOKIE_INFO)) return false
    val cookieManager = WebViewCompat.getProfile(view).cookieManager
    val present = CookieManagerCompat.getCookieInfo(cookieManager, url)
        .mapNotNull { line ->
            val pair = line.substringBefore(';')
            val name = pair.substringBefore('=').trim()
            val value = pair.substringAfter('=', "").trim()
            name.takeIf { it.isNotEmpty() && value.isNotEmpty() }
        }.toSet()
    return (0 until required.length()).all { idx ->
        val name = required.optString(idx)
        name.isNotEmpty() && name in present
    }
}

internal fun runDeclarativeConfirmation(
    view: WebView,
    targetUrl: String,
    conf: JSONObject,
    handler: Handler,
    isCancelled: () -> Boolean,
    timeoutMs: Long = 5_000L,
    onDone: (Boolean) -> Unit,
) {
    val deadline = SystemClock.elapsedRealtime() + timeoutMs
    var submitted = false
    var stableUrl: String? = null
    var stableSince = 0L

    fun buildScript(): String = """
        (() => {
          try {
            const conf = JSON.parse(${JSONObject.quote(conf.toString())});
            const auto = conf.auto || {};
            const norm = s => String(s || '').replace(/\s+/g, ' ').trim();
            const qOne = (root, sel) => {
              if (!sel) return null;
              try {
                const list = [...root.querySelectorAll(sel)];
                return list.length === 1 ? list[0] : null;
              } catch (_) { return null; }
            };
            const gate = conf.selector ? document.querySelector(conf.selector) : null;
            const ready = conf.readySelector ? document.querySelector(conf.readySelector) : null;
            if (!gate && (!conf.readySelector || ready)) {
              const marker = window.__parkConfirmationDocument ||= crypto.randomUUID();
              return 'READY:' + marker;
            }
            if (!gate) return 'NO_GATE';
            if (${if (submitted) "true" else "false"}) return 'WAITING';

            const quest = auto.questionnaire;
            if (quest && quest.rowSelector) {
              let rows = [];
              try { rows = [...document.querySelectorAll(quest.rowSelector)]; } catch (_) { return 'NOT_MATCHED'; }
              if (rows.length > 0) {
                const form = rows[0].closest('form');
                if (!form || !rows.every(r => r.closest('form') === form)) return 'NOT_MATCHED';
                const submitBtn = qOne(form, quest.submitSelector);
                if (!submitBtn) return 'NOT_MATCHED';
                const answers = Array.isArray(quest.answers) ? quest.answers : [];
                const planned = [];
                for (const row of rows) {
                  const candidateTexts = new Set();
                  row.querySelectorAll('*').forEach(el => {
                    if (!el.closest('label') && !el.querySelector('input,select')) {
                      const t = norm(el.textContent);
                      if (t) candidateTexts.add(t);
                    }
                  });
                  let rowMinusLabels = '';
                  row.childNodes.forEach(n => {
                    if (n.nodeType === 3) rowMinusLabels += ' ' + n.textContent;
                    else if (n.nodeType === 1 && !n.matches('label,select,input,button')) rowMinusLabels += ' ' + n.textContent;
                  });
                  const stripped = norm(rowMinusLabels);
                  if (stripped) candidateTexts.add(stripped);
                  const matched = answers.filter(a => {
                    const q = norm(a && a.question);
                    return q && (candidateTexts.has(q) || norm(row.textContent).startsWith(q));
                  });
                  if (matched.length !== 1) return 'NOT_MATCHED';
                  const targetAns = norm(matched[0].answer);
                  const options = [...row.querySelectorAll('input[type="radio"],input[type="checkbox"]')].filter(inp => {
                    const lbl = inp.closest('label') || (inp.id ? row.querySelector('label[for="' + CSS.escape(inp.id) + '"]') : null);
                    const text = norm(lbl ? lbl.textContent : (inp.parentElement ? inp.parentElement.textContent : ''));
                    return text === targetAns;
                  });
                  if (options.length !== 1) return 'NOT_MATCHED';
                  planned.push(options[0]);
                }
                planned.forEach(opt => { if (!opt.checked) opt.click(); });
                submitBtn.click();
                return 'SUBMITTED';
              }
            }

            if (auto.birthDate) {
              const bd = auto.birthDate;
              const setField = (el, val) => {
                if (el.tagName === 'SELECT') {
                  const num = String(Number(val));
                  const opt = [...el.options].find(o => o.value === val || o.value === num || norm(o.text) === val || norm(o.text) === num);
                  if (!opt) return false;
                  el.value = opt.value;
                } else {
                  el.value = val;
                }
                el.dispatchEvent(new Event('input', {bubbles: true}));
                el.dispatchEvent(new Event('change', {bubbles: true}));
                return true;
              };
              const dateEl = qOne(document, bd.dateSelector);
              const yearEl = qOne(document, bd.yearSelector);
              const monthEl = qOne(document, bd.monthSelector);
              const dayEl = qOne(document, bd.daySelector);
              const btn = qOne(document, auto.clickSelector);
              const fields = dateEl ? [dateEl] : (yearEl && monthEl && dayEl ? [yearEl, monthEl, dayEl] : null);
              if (!fields || !btn) return 'NOT_MATCHED';
              const form = fields[0].closest('form');
              if (!form || !fields.every(f => f.closest('form') === form) || btn.closest('form') !== form) return 'NOT_MATCHED';
              const chk = auto.checkSelector ? qOne(document, auto.checkSelector) : null;
              if (auto.checkSelector && (!chk || chk.closest('form') !== form)) return 'NOT_MATCHED';
              const allowedSet = new Set([...fields, ...(chk ? [chk] : []), btn]);
              const unexpected = [...form.querySelectorAll('input,select,textarea')].some(el =>
                !allowedSet.has(el) && el.type !== 'hidden' && el.type !== 'submit' && el.type !== 'button'
              );
              if (unexpected) return 'NOT_MATCHED';
              if (dateEl ? !setField(dateEl, '1999-12-31') : !(setField(yearEl, '1999') && setField(monthEl, '12') && setField(dayEl, '31'))) return 'NOT_MATCHED';
              if (chk && !chk.checked) chk.click();
              btn.click();
              return 'SUBMITTED';
            }

            if (auto.clickSelector) {
              const btn = qOne(document, auto.clickSelector);
              if (!btn) return 'NOT_MATCHED';
              if (auto.checkSelector) {
                const chk = qOne(document, auto.checkSelector);
                if (!chk) return 'NOT_MATCHED';
                if (!chk.checked) chk.click();
              }
              btn.click();
              return 'SUBMITTED';
            }
            return 'NOT_MATCHED';
          } catch (_) {
            return 'ERROR';
          }
        })()
    """.trimIndent()

    fun step() {
        if (isCancelled() || SystemClock.elapsedRealtime() >= deadline) {
            onDone(false)
            return
        }
        view.evaluateJavascript(buildScript()) { raw ->
            if (isCancelled()) {
                onDone(false)
                return@evaluateJavascript
            }
            val state = raw?.trim('"')
            when {
                state?.startsWith("READY:") == true -> {
                    val url = view.url?.takeIf { runCatching { android.net.Uri.parse(it).scheme.equals("https", true) }.getOrDefault(false) } ?: targetUrl
                    val cookiesOk = conf.optJSONArray("requiredCookies")?.let { it.length() == 0 } ?: true
                    if (cookiesOk || hasRequiredConfirmationCookies(view, url, conf)) {
                        val stableDocument = "$url:$state"
                        if (stableUrl != stableDocument) { stableUrl = stableDocument; stableSince = SystemClock.elapsedRealtime() }
                        if (SystemClock.elapsedRealtime() - stableSince >= 500) onDone(true)
                        else handler.postDelayed(::step, 250)
                    } else {
                        stableUrl = null
                        handler.postDelayed(::step, 250)
                    }
                }
                state == "SUBMITTED" -> {
                    stableUrl = null
                    submitted = true
                    handler.postDelayed(::step, 350)
                }
                state == "WAITING" -> handler.postDelayed(::step, 300)
                else -> {
                    stableUrl = null
                    // NO_GATE / NOT_MATCHED / ERROR: if still loading, retry briefly before deadline, else done.
                    if (SystemClock.elapsedRealtime() + 300 < deadline && !submitted) {
                        handler.postDelayed(::step, 300)
                    } else {
                        onDone(false)
                    }
                }
            }
        }
    }
    step()
}
