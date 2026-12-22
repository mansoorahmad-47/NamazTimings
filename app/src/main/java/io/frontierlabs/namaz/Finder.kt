package io.frontierlabs.namaz

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.webkit.*
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.frontierlabs.namaz.core.Lang

private const val FINDER_HOST = "qiblafinder.withgoogle.com"

private fun Uri.isFinder() = scheme == "https" && host == FINDER_HOST &&
    (port == -1 || port == 443) && userInfo == null

@SuppressLint("SetJavaScriptEnabled")
internal fun WebSettings.configureFinder(camera: Boolean, location: Boolean) {
    javaScriptEnabled = true
    domStorageEnabled = true
    allowFileAccess = false
    allowContentAccess = false
    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
    setGeolocationEnabled(location)
    // Google's live preview is an inline autoplay video behind the direction
    // overlay. The user already chose Use camera before this WebView opened.
    mediaPlaybackRequiresUserGesture = !camera
}

@Composable
internal fun FinderButton(lang: Lang) {
    val s = LocalStr.current
    var ask by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf(false) }
    val permissions = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { open = true }

    OutlinedButton(
        onClick = { ask = true },
        modifier = Modifier.widthIn(max = 380.dp).fillMaxWidth().heightIn(min = 50.dp),
        shape = R16,
    ) {
        Glyph(R.drawable.ic_camera, 22)
        Spacer(Modifier.width(10.dp))
        Text(s.onlineFinder)
    }
    // Location might already be enabled for the local city picker. Ask before
    // allowing Google's page to use it, even if Android won't prompt again.
    if (ask) AlertDialog(
        onDismissRequest = { ask = false },
        icon = { Glyph(R.drawable.ic_camera, 30, GREEN) },
        title = { Text(s.onlineFinder) },
        text = { Text(s.finderAccess) },
        confirmButton = {
            Button(onClick = {
                ask = false
                permissions.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.ACCESS_COARSE_LOCATION))
            }) { Text(s.finderAllow) }
        },
        dismissButton = { TextButton(onClick = { ask = false }) { Text(s.cancel) } },
    )
    if (open) FinderPage(lang) { open = false }
}

@Composable
private fun FinderPage(lang: Lang, close: () -> Unit) {
    val context = LocalContext.current
    val s = LocalStr.current
    val url = "https://$FINDER_HOST/intl/${lang.code}/"
    val hasWebView = remember { WebView.getCurrentWebViewPackage() != null }
    var failed by remember { mutableStateOf(!hasWebView) }
    var loading by remember { mutableStateOf(true) }
    fun allowed(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    val camera = allowed(Manifest.permission.CAMERA)
    val location = allowed(Manifest.permission.ACCESS_COARSE_LOCATION)
    fun browser() {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { Toast.makeText(context, s.noBrowser, Toast.LENGTH_SHORT).show() }
    }

    // End this session, including any video stream, when the app leaves the foreground.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { close() }
    FullPage(s.onlineFinder, close, action = {
        IconButton(onClick = { browser() }) {
            Glyph(R.drawable.ic_external, 22, GREEN, s.openBrowser)
        }
    }) {
        if (!camera || !location) {
            Text(s.finderLimited, Modifier.padding(bottom = 10.dp), color = AMBER, fontSize = 13.sp)
        }
        if (failed) {
            Column(Modifier.fillMaxWidth().padding(vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(s.finderError)
                Button(onClick = { browser() }) { Text(s.openBrowser) }
                TextButton(onClick = close) { Text(s.close) }
            }
        } else {
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            AndroidView(
                modifier = Modifier.fillMaxWidth().weight(1f),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.configureFinder(camera, location)
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                if (!request.isForMainFrame || request.url.isFinder()) return false
                                if (request.hasGesture() && request.url.scheme == "https") {
                                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, request.url)) }
                                }
                                return true
                            }
                            override fun onPageFinished(view: WebView, url: String) { loading = false }
                            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                                if (request.isForMainFrame) failed = true
                            }
                            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                                if (request.isForMainFrame) failed = true
                            }
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onPermissionRequest(request: PermissionRequest) {
                                val video = PermissionRequest.RESOURCE_VIDEO_CAPTURE
                                if (camera && request.origin.isFinder() && video in request.resources &&
                                    allowed(Manifest.permission.CAMERA)) {
                                    request.grant(arrayOf(video))
                                } else request.deny()
                            }
                            override fun onGeolocationPermissionsShowPrompt(
                                origin: String, callback: GeolocationPermissions.Callback,
                            ) {
                                val grant = location && Uri.parse(origin).isFinder() &&
                                    allowed(Manifest.permission.ACCESS_COARSE_LOCATION)
                                callback.invoke(origin, grant, false)
                            }
                        }
                        loadUrl(url)
                    }
                },
                onRelease = { view ->
                    view.stopLoading()
                    view.destroy()
                },
            )
        }
    }
}
