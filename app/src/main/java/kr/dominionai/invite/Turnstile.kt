package kr.dominionai.invite

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout

/**
 * Hidden 1dp WebView that only issues Cloudflare Turnstile tokens for the
 * register call. The whole visible UI is native Jetpack Compose.
 */
class TokenProvider {
    private val queue = ArrayDeque<String>()
    private var waiter: CompletableDeferred<String>? = null
    var reset: (() -> Unit)? = null

    fun onToken(t: String) {
        if (t.isBlank()) return
        val w: CompletableDeferred<String>?
        synchronized(this) {
            w = waiter
            if (w != null) waiter = null else queue.addLast(t)
        }
        w?.complete(t)
    }

    suspend fun take(): String {
        val ready = synchronized(this) { if (queue.isNotEmpty()) queue.removeFirst() else null }
        if (ready != null) {
            reset?.invoke()
            return ready
        }
        val d = CompletableDeferred<String>()
        synchronized(this) { waiter = d }
        val tok = withTimeout(20000) { d.await() }
        reset?.invoke()
        return tok
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun TurnstileBox(provider: TokenProvider) {
    AndroidView(
        modifier = Modifier.size(1.dp),
        factory = { ctx ->
            val handler = Handler(Looper.getMainLooper())
            val web = WebView(ctx)
            web.settings.javaScriptEnabled = true
            web.settings.domStorageEnabled = true
            web.webViewClient = WebViewClient()
            web.addJavascriptInterface(object {
                @JavascriptInterface fun onToken(t: String) { provider.onToken(t) }
                @JavascriptInterface fun onError(e: String) {}
            }, "DominionTS")
            provider.reset = { handler.post { web.evaluateJavascript("window.__resetTs&&window.__resetTs()", null) } }
            val html = """
                <!doctype html><html><head><meta charset="utf-8"></head>
                <body><div id="ts"></div>
                <script>
                var wid=null;
                function init(){
                  try{
                    wid=turnstile.render('#ts',{sitekey:'$SITE_KEY',action:'verify',appearance:'interaction-only',
                      callback:function(t){DominionTS.onToken(t);},
                      'error-callback':function(c){DominionTS.onError(String(c));},
                      'expired-callback':function(){}});
                  }catch(e){}
                }
                window.__resetTs=function(){try{if(wid!==null)turnstile.reset(wid);}catch(e){}};
                </script>
                <script src="https://challenges.cloudflare.com/turnstile/v0/api.js?render=explicit&onload=init" async defer></script>
                </body></html>
            """.trimIndent()
            web.loadDataWithBaseURL(BASE, html, "text/html", "utf-8", null)
            web
        }
    )
}
