package com.dgain360.rasapos

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.JsPromptResult
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.sunmi.peripheral.printer.InnerPrinterCallback
import com.sunmi.peripheral.printer.InnerPrinterException
import com.sunmi.peripheral.printer.InnerPrinterManager
import com.sunmi.peripheral.printer.SunmiPrinterService

class MainActivity : AppCompatActivity() {

    // সরাসরি Apps Script URL দিলে দ্রুত লোড হবে এবং WordPress-এর কিছু দেখা যাবে না
    private val posUrl = "https://script.google.com/macros/s/AKfycbx-FlRL_qrzI2rJBz4LOW4b9gj8Kts1SWEDqdIYbKD_VpyHigLe8F0eqkLLBxXORP_g/exec"

    private lateinit var webView: WebView
    private var sunmiPrinter: SunmiPrinterService? = null
    private var fileUploadCallback: ValueCallback<Array<Uri>>? = null

    private val filePicker = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uris = WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
        fileUploadCallback?.onReceiveValue(uris)
        fileUploadCallback = null
    }

    private val innerPrinterCallback = object : InnerPrinterCallback() {
        override fun onConnected(service: SunmiPrinterService) {
            sunmiPrinter = service
        }

        override fun onDisconnected() {
            sunmiPrinter = null
        }
    }

    private fun bindSunmiPrinter() {
        try {
            InnerPrinterManager.getInstance().bindService(applicationContext, innerPrinterCallback)
        } catch (_: InnerPrinterException) {}
    }

    private fun printBase64Raw(base64Data: String): Boolean {
        return try {
            val printer = sunmiPrinter
            if (printer == null) {
                bindSunmiPrinter()
                return false
            }
            val bytes = Base64.decode(base64Data, Base64.DEFAULT)
            printer.sendRAWData(bytes, null)
            true
        } catch (_: Exception) {
            false
        }
    }

    inner class SunmiJsBridge {
        @JavascriptInterface
        fun sendRAWData(base64Data: String): Boolean = printBase64Raw(base64Data)

        @JavascriptInterface
        fun isReady(): Boolean = sunmiPrinter != null
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        bindSunmiPrinter()

        webView = WebView(this)
        setContentView(webView)

        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        // Apps Script-এর ভেতরের iframe চিনতে এই tag যোগ করা হয়েছে
        settings.userAgentString = settings.userAgentString + " RasaSunmiAPK/1.0"

        // Google Apps Script লগইন / সেশন চালানোর জন্য জরুরি
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)

        webView.addJavascriptInterface(SunmiJsBridge(), "sunmiInnerPrinter")

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean {
                return if (url.startsWith("http://") || url.startsWith("https://")) {
                    false
                } else {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    } catch (_: Exception) {}
                    true
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            // Apps Script iframe থেকেও কোনো পপআপ ছাড়াই ১ ক্লিকে সাইলেন্ট প্রিন্ট!
            override fun onJsPrompt(
                view: WebView?,
                url: String?,
                message: String?,
                defaultValue: String?,
                result: JsPromptResult?
            ): Boolean {
                if (message != null && message.startsWith("__SUNMI_PRINT__")) {
                    val ok = printBase64Raw(message.removePrefix("__SUNMI_PRINT__"))
                    result?.confirm(if (ok) "OK" else "ERR")
                    return true
                }
                return super.onJsPrompt(view, url, message, defaultValue, result)
            }

            override fun onShowFileChooser(
                view: WebView,
                callback: ValueCallback<Array<Uri>>,
                params: FileChooserParams
            ): Boolean {
                fileUploadCallback?.onReceiveValue(null)
                fileUploadCallback = callback
                return try {
                    filePicker.launch(params.createIntent())
                    true
                } catch (_: Exception) {
                    fileUploadCallback = null
                    false
                }
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    finish()
                }
            }
        })

        webView.loadUrl(posUrl)
    }

    override fun onDestroy() {
        try {
            InnerPrinterManager.getInstance().unBindService(applicationContext, innerPrinterCallback)
        } catch (_: Exception) {}
        super.onDestroy()
    }
}
