package com.example.chzzkvod.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.chzzkvod.Graph
import com.example.chzzkvod.core.ChzzkApi
import com.example.chzzkvod.core.UserStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.URLEncoder

/**
 * 네이버 로그인 페이지(QR 코드 로그인 화면)를 TV 에 띄우고,
 * 휴대폰 네이버 앱으로 QR 을 스캔해 승인하면 생기는 로그인 쿠키(NID_AUT, NID_SES)를 가져온다.
 * 네이버 비밀번호는 이 앱이 직접 받지 않는다.
 */
private val LOGIN_URL: String =
    "https://nid.naver.com/nidlogin.login?mode=qrcode&url=" +
        URLEncoder.encode("https://chzzk.naver.com/", "UTF-8")

/** QR 탭이 기본으로 안 열려 있으면 "QR" 글자가 있는 탭을 대신 눌러준다. */
private const val CLICK_QR_TAB_JS = """
(function () {
  try {
    if (location.hostname.indexOf('nid.naver.com') < 0) return;
    var els = document.querySelectorAll('a,button,li,span,label,div');
    for (var i = 0; i < els.length; i++) {
      var el = els[i];
      if (el.children && el.children.length > 2) continue;
      var t = (el.innerText || '').replace(/\s/g, '');
      if (t === 'QR코드' || t === 'QR코드로그인' || t === 'QR로그인' || t === 'QR') { el.click(); break; }
    }
  } catch (e) {}
})();
"""

private class WebHolder {
    var view: WebView? = null
}

private fun parseCookies(raw: String?): Map<String, String> {
    if (raw.isNullOrBlank()) return emptyMap()
    val out = HashMap<String, String>()
    for (part in raw.split(';')) {
        val i = part.indexOf('=')
        if (i <= 0) continue
        out[part.substring(0, i).trim()] = part.substring(i + 1).trim()
    }
    return out
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LoginScreen(
    onSuccess: (UserStatus) -> Unit,
    onCancel: () -> Unit,
) {
    var message by remember { mutableStateOf("화면에 QR 코드가 보이면 휴대폰 네이버 앱으로 스캔해 주세요.") }
    val holder = remember { WebHolder() }
    val cancelFocus = remember { FocusRequester() }

    // 로그인 쿠키가 생겼는지 1초마다 확인
    LaunchedEffect(Unit) {
        var lastBad: String? = null
        while (true) {
            delay(1000)
            val cookies = parseCookies(
                try {
                    CookieManager.getInstance().getCookie("https://chzzk.naver.com")
                } catch (e: Exception) {
                    null
                },
            )
            val auth = cookies["NID_AUT"]
            val ses = cookies["NID_SES"]
            if (auth.isNullOrBlank() || ses.isNullOrBlank()) continue
            val sig = "$auth/$ses"
            if (sig == lastBad) continue

            message = "로그인 확인 중…"
            Graph.session.save(auth, ses)
            val st = try {
                withContext(Dispatchers.IO) { Graph.api.userStatus() }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                null
            }
            if (st != null && st.loggedIn) {
                try {
                    CookieManager.getInstance().flush()
                } catch (e: Exception) {
                    // 무시
                }
                onSuccess(st)
                return@LaunchedEffect
            }
            Graph.session.clear()
            lastBad = sig
            message = "로그인 확인에 실패했어요. 다시 시도해 주세요."
        }
    }

    LaunchedEffect(Unit) {
        delay(300)
        cancelFocus.tryRequestFocus()
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 48.dp, vertical = 28.dp),
        horizontalArrangement = Arrangement.spacedBy(32.dp),
    ) {
        Column(modifier = Modifier.width(360.dp).fillMaxHeight()) {
            Text(text = "QR 로그인", color = Accent, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = "1. 휴대폰에서 네이버 앱을 열고 로그인되어 있는지 확인해요.\n" +
                    "2. 앱의 QR/코드 스캔(그린닷 → 렌즈 등)으로 오른쪽 QR 코드를 스캔해요.\n" +
                    "3. 휴대폰에 나오는 '로그인'을 승인하면 TV 가 자동으로 넘어가요.",
                color = Color(0xFFD0D0D6),
                fontSize = 16.sp,
                lineHeight = 24.sp,
            )
            Spacer(modifier = Modifier.height(20.dp))
            Text(text = message, color = Accent, fontSize = 15.sp, lineHeight = 22.sp)
            Spacer(modifier = Modifier.height(24.dp))
            TvButton(text = "취소", onClick = onCancel, focusRequester = cancelFocus)
            Spacer(modifier = Modifier.height(12.dp))
            TvButton(text = "새로고침", onClick = { holder.view?.loadUrl(LOGIN_URL) })
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "QR 이 안 보이면 오른쪽 화면의 'QR코드' 탭을 리모컨으로 선택해 주세요. (→ 방향키로 화면 이동)",
                color = TextSub,
                fontSize = 13.sp,
                lineHeight = 19.sp,
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White),
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        holder.view = this
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        // QR 로그인 탭은 데스크톱 로그인 화면에만 있어서 PC 브라우저처럼 보이게 한다.
                        settings.userAgentString = ChzzkApi.USER_AGENT
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        val cm = CookieManager.getInstance()
                        cm.setAcceptCookie(true)
                        cm.setAcceptThirdPartyCookies(this, true)
                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                                message = "페이지를 불러오는 중…"
                            }

                            override fun onPageFinished(view: WebView, url: String?) {
                                message = "QR 코드를 휴대폰 네이버 앱으로 스캔해 주세요."
                                view.evaluateJavascript(CLICK_QR_TAB_JS, null)
                            }

                            override fun onReceivedError(
                                view: WebView,
                                request: WebResourceRequest,
                                error: WebResourceError,
                            ) {
                                if (request.isForMainFrame) {
                                    message = "페이지를 불러오지 못했어요. 인터넷 연결을 확인하고 새로고침을 눌러 주세요."
                                }
                            }

                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                val scheme = request.url.scheme ?: return false
                                // 앱 실행용 주소(naversearchapp:// 등)는 TV 에서 열 수 없으니 무시
                                return scheme != "http" && scheme != "https"
                            }
                        }
                        loadUrl(LOGIN_URL)
                    }
                },
            )
        }
    }
}
