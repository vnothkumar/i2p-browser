package org.i2pbrowser.app

import android.content.Context
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import org.i2pbrowser.app.databinding.ActivityMainBinding
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebRequestError

/**
 * Minimal, privacy-hardened I2P-Only Browser Activity.
 *
 * Security & privacy invariants:
 * - Opens in a neutral blank state (no remote home page, no search engine).
 * - Normalizes bare .i2p inputs to http:// and validates every navigation/redirect
 *   against [I2pPolicy] before and inside GeckoView's NavigationDelegate.
 * - Fails closed on proxy errors or disallowed URLs with local offline HTML pages.
 * - Uses private GeckoSession isolation and cleans up session data on reset/exit.
 */
class MainActivity : AppCompatActivity(), SettingsDialogFragment.Listener {

    private lateinit var binding: ActivityMainBinding
    private lateinit var settingsStore: BrowserSettings
    private lateinit var runtime: GeckoRuntime
    private lateinit var session: GeckoSession
    private lateinit var autocompleteAdapter: AddressAutocompleteAdapter

    private var proxySettings: ProxySettings = ProxySettings()
    private val sessionVisitedHosts = linkedSetOf<String>()

    private var canGoBack = false
    private var canGoForward = false
    private var isLoading = false
    private var currentDisplayUrl: String? = null
    private var lastRequestedUrl: String? = null
    private var expectInternalHtmlLoad = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        settingsStore = BrowserSettings(this)
        proxySettings = settingsStore.getProxySettings()
        runtime = GeckoRuntimeManager.getOrCreateRuntime(this, proxySettings)

        setupUiControls()
        attachNewPrivateSession()
        updateProxyStatusViews()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (canGoBack) {
                    session.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    override fun onDestroy() {
        val finishing = isFinishing
        if (::session.isInitialized) {
            session.close()
        }
        if (finishing && ::runtime.isInitialized) {
            GeckoRuntimeManager.clearAllSessionData(runtime)
        }
        super.onDestroy()
    }

    override fun onSettingsUpdated(newSettings: ProxySettings) {
        val proxyChanged = newSettings.proxyHost != proxySettings.proxyHost ||
            newSettings.proxyPort != proxySettings.proxyPort
        proxySettings = newSettings
        GeckoRuntimeManager.updateProxySettings(this, newSettings)
        updateProxyStatusViews()

        val notice = if (proxyChanged) {
            "Proxy updated to ${newSettings.proxyHost}:${newSettings.proxyPort}"
        } else {
            "Settings updated"
        }
        Toast.makeText(this, notice, Toast.LENGTH_SHORT).show()
    }

    override fun onLocalHostsUpdated() {
        autocompleteAdapter.notifyDataSetChanged()
    }

    private fun setupUiControls() {
        autocompleteAdapter = AddressAutocompleteAdapter(this) {
            (sessionVisitedHosts + settingsStore.getLocalHosts()).distinct()
        }
        binding.addressInput.setAdapter(autocompleteAdapter)

        binding.addressInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                submitAddressBarInput()
                true
            } else {
                false
            }
        }

        binding.addressInput.setOnItemClickListener { _, _, position, _ ->
            val selectedHost = autocompleteAdapter.getItem(position)
            binding.addressInput.setText(selectedHost, false)
            submitAddressBarInput()
        }

        binding.backButton.setOnClickListener {
            if (canGoBack) session.goBack()
        }

        binding.forwardButton.setOnClickListener {
            if (canGoForward) session.goForward()
        }

        binding.reloadStopButton.setOnClickListener {
            if (isLoading) {
                session.stop()
            } else if (currentDisplayUrl != null && currentDisplayUrl != "about:blank") {
                session.reload()
            }
        }

        binding.clearSessionButton.setOnClickListener {
            resetPrivateSession()
        }

        binding.settingsButton.setOnClickListener {
            SettingsDialogFragment().show(supportFragmentManager, SettingsDialogFragment.TAG)
        }

        updateNavButtons()
    }

    private fun attachNewPrivateSession() {
        if (::session.isInitialized) {
            session.close()
        }

        session = GeckoRuntimeManager.createPrivateSession().apply {
            navigationDelegate = createNavigationDelegate()
            progressDelegate = createProgressDelegate()
            contentDelegate = createContentDelegate()
            permissionDelegate = createPermissionDelegate()
        }

        session.open(runtime)
        binding.geckoView.setSession(session)

        canGoBack = false
        canGoForward = false
        isLoading = false
        currentDisplayUrl = null
        lastRequestedUrl = null
        updateNavButtons()
        showNeutralState(true)
        binding.addressInput.setText("", false)
    }

    private fun resetPrivateSession() {
        sessionVisitedHosts.clear()
        if (::session.isInitialized) {
            session.close()
        }
        GeckoRuntimeManager.clearAllSessionData(runtime).accept(
            {
                runOnUiThread {
                    attachNewPrivateSession()
                    Toast.makeText(this, R.string.session_cleared_toast, Toast.LENGTH_SHORT).show()
                }
            },
            {
                runOnUiThread {
                    attachNewPrivateSession()
                    Toast.makeText(this, R.string.session_cleared_toast, Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    private fun submitAddressBarInput() {
        hideKeyboard()
        binding.addressInput.dismissDropDown()
        val raw = binding.addressInput.text?.toString().orEmpty()

        when (val decision = I2pPolicy.normalizeUserInput(raw, proxySettings.toPolicyConfig())) {
            is I2pPolicy.Decision.Allowed -> {
                if (decision.normalizedUrl == "about:blank") {
                    currentDisplayUrl = null
                    lastRequestedUrl = null
                    showNeutralState(true)
                    session.load(GeckoSession.Loader().uri("about:blank"))
                } else {
                    loadValidatedUrl(decision.normalizedUrl)
                }
            }
            is I2pPolicy.Decision.Blocked -> {
                showNeutralState(false)
                loadInternalHtml(LocalHtmlPages.buildBlockedUrlHtml(decision.rawTarget, decision.message))
            }
        }
    }

    private fun loadValidatedUrl(url: String) {
        showNeutralState(false)
        lastRequestedUrl = url
        binding.addressInput.setText(url, false)
        session.load(GeckoSession.Loader().uri(url))
    }

    private fun loadInternalHtml(html: String) {
        expectInternalHtmlLoad = true
        session.load(GeckoSession.Loader().data(html, "text/html"))
    }

    private fun createNavigationDelegate(): GeckoSession.NavigationDelegate {
        return object : GeckoSession.NavigationDelegate {
            override fun onLoadRequest(
                session: GeckoSession,
                request: GeckoSession.NavigationDelegate.LoadRequest
            ): GeckoResult<AllowOrDeny> {
                val uri = request.uri

                // Allow internally generated offline error pages initiated by the app itself.
                if (uri.startsWith("data:text/html") && expectInternalHtmlLoad && request.triggerUri == null) {
                    expectInternalHtmlLoad = false
                    return GeckoResult.fromValue(AllowOrDeny.ALLOW)
                }

                return when (val decision = I2pPolicy.evaluateRequest(uri, proxySettings.toPolicyConfig())) {
                    is I2pPolicy.Decision.Allowed -> {
                        if (request.target == GeckoSession.NavigationDelegate.TARGET_WINDOW_NEW) {
                            runOnUiThread { loadValidatedUrl(decision.normalizedUrl) }
                            GeckoResult.fromValue(AllowOrDeny.DENY)
                        } else {
                            GeckoResult.fromValue(AllowOrDeny.ALLOW)
                        }
                    }
                    is I2pPolicy.Decision.Blocked -> {
                        runOnUiThread {
                            showNeutralState(false)
                            loadInternalHtml(
                                LocalHtmlPages.buildBlockedUrlHtml(decision.rawTarget, decision.message)
                            )
                        }
                        GeckoResult.fromValue(AllowOrDeny.DENY)
                    }
                }
            }

            override fun onLoadError(
                session: GeckoSession,
                uri: String?,
                error: WebRequestError
            ): GeckoResult<String>? {
                val targetUri = uri ?: lastRequestedUrl.orEmpty()
                val html = if (
                    error.category == WebRequestError.ERROR_CATEGORY_PROXY ||
                    error.code == WebRequestError.ERROR_PROXY_CONNECTION_REFUSED ||
                    error.code == WebRequestError.ERROR_UNKNOWN_PROXY_HOST ||
                    error.code == WebRequestError.ERROR_CONNECTION_REFUSED
                ) {
                    LocalHtmlPages.buildProxyUnreachableHtml(
                        failedUri = targetUri,
                        proxyHost = proxySettings.proxyHost,
                        proxyPort = proxySettings.proxyPort,
                        errorDetail = "WebRequestError(category=${error.category}, code=${error.code})"
                    )
                } else {
                    LocalHtmlPages.buildLoadErrorHtml(
                        failedUri = targetUri,
                        errorDetail = "WebRequestError(category=${error.category}, code=${error.code})"
                    )
                }
                expectInternalHtmlLoad = true
                return GeckoResult.fromValue(LocalHtmlPages.toBase64DataUri(html))
            }

            override fun onLocationChange(
                session: GeckoSession,
                url: String?,
                perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
                hasUserGesture: Boolean
            ) {
                runOnUiThread {
                    if (url.isNullOrBlank() || url == "about:blank") {
                        currentDisplayUrl = null
                        showNeutralState(true)
                        binding.addressInput.setText("", false)
                    } else if (url.startsWith("data:")) {
                        currentDisplayUrl = lastRequestedUrl
                        showNeutralState(false)
                    } else {
                        currentDisplayUrl = url
                        showNeutralState(false)
                        binding.addressInput.setText(url, false)
                        I2pPolicy.extractNormalizedHost(url)?.let { host ->
                            if (I2pPolicy.isValidI2pHost(host)) {
                                sessionVisitedHosts.add(host)
                            }
                        }
                    }
                }
            }

            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
                runOnUiThread {
                    this@MainActivity.canGoBack = canGoBack
                    updateNavButtons()
                }
            }

            override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) {
                runOnUiThread {
                    this@MainActivity.canGoForward = canGoForward
                    updateNavButtons()
                }
            }

            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
                // Keep all validated navigations inside the single private session.
                return null
            }
        }
    }

    private fun createProgressDelegate(): GeckoSession.ProgressDelegate {
        return object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                runOnUiThread {
                    isLoading = true
                    binding.loadingProgress.visibility = View.VISIBLE
                    binding.reloadStopButton.setImageResource(R.drawable.ic_close)
                }
            }

            override fun onPageStop(session: GeckoSession, success: Boolean) {
                runOnUiThread {
                    isLoading = false
                    binding.loadingProgress.visibility = View.GONE
                    binding.reloadStopButton.setImageResource(R.drawable.ic_refresh)
                }
            }

            override fun onProgressChange(session: GeckoSession, progress: Int) {
                runOnUiThread {
                    binding.loadingProgress.progress = progress.coerceIn(0, 100)
                }
            }
        }
    }

    private fun createContentDelegate(): GeckoSession.ContentDelegate {
        return object : GeckoSession.ContentDelegate {
            override fun onCrash(session: GeckoSession) {
                runOnUiThread {
                    attachNewPrivateSession()
                    showNeutralState(false)
                    loadInternalHtml(
                        LocalHtmlPages.buildLoadErrorHtml(
                            failedUri = lastRequestedUrl.orEmpty(),
                            errorDetail = "Gecko content process crashed; a fresh private session was started."
                        )
                    )
                }
            }

            override fun onKill(session: GeckoSession) {
                runOnUiThread {
                    attachNewPrivateSession()
                }
            }
        }
    }

    private fun createPermissionDelegate(): GeckoSession.PermissionDelegate {
        return object : GeckoSession.PermissionDelegate {
            override fun onAndroidPermissionsRequest(
                session: GeckoSession,
                permissions: Array<String>?,
                callback: GeckoSession.PermissionDelegate.Callback
            ) {
                callback.reject()
            }

            override fun onContentPermissionRequest(
                session: GeckoSession,
                perm: GeckoSession.PermissionDelegate.ContentPermission
            ): GeckoResult<Int> {
                // Deny geolocation, notifications, persistent storage, XR, DRM, and autoplay by default.
                return GeckoResult.fromValue(GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY)
            }

            override fun onMediaPermissionRequest(
                session: GeckoSession,
                uri: String,
                video: Array<GeckoSession.PermissionDelegate.MediaSource>?,
                audio: Array<GeckoSession.PermissionDelegate.MediaSource>?,
                callback: GeckoSession.PermissionDelegate.MediaCallback
            ) {
                // Deny camera and microphone access by default.
                callback.reject()
            }
        }
    }

    private fun showNeutralState(visible: Boolean) {
        binding.neutralEmptyState.visibility = if (visible) View.VISIBLE else View.GONE
        binding.geckoView.visibility = if (visible) View.INVISIBLE else View.VISIBLE
    }

    private fun updateNavButtons() {
        binding.backButton.isEnabled = canGoBack
        binding.backButton.alpha = if (canGoBack) 1.0f else 0.35f
        binding.forwardButton.isEnabled = canGoForward
        binding.forwardButton.alpha = if (canGoForward) 1.0f else 0.35f
    }

    private fun updateProxyStatusViews() {
        val proxyText = "Proxy: ${proxySettings.proxyHost}:${proxySettings.proxyPort}"
        binding.proxyStatusText.text = proxyText
        binding.statusBadge.text = "${proxySettings.proxyHost}:${proxySettings.proxyPort} • .i2p"
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(binding.addressInput.windowToken, 0)
        binding.addressInput.clearFocus()
    }
}
