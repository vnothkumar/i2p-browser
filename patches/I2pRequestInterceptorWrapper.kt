package org.mozilla.i2p

import mozilla.components.concept.engine.EngineSession
import mozilla.components.concept.engine.request.RequestInterceptor

/**
 * Drop-in RequestInterceptor wrapper for Mozilla Fenix (AppRequestInterceptor)
 * or Focus for Android (FocusRequestInterceptor).
 */
class I2pRequestInterceptorWrapper(
    private val delegate: RequestInterceptor? = null,
    private val policyConfigProvider: () -> I2pPolicy.PolicyConfig = { I2pPolicy.PolicyConfig() }
) : RequestInterceptor {

    override fun onLoadRequest(
        engineSession: EngineSession,
        uri: String,
        lastUri: String?,
        hasUserGesture: Boolean,
        isSameDomain: Boolean,
        isRedirect: Boolean,
        isDirectNavigation: Boolean,
        isSubframeRequest: Boolean
    ): RequestInterceptor.InterceptionResponse? {
        return when (val decision = I2pPolicy.evaluateRequest(uri, policyConfigProvider())) {
            is I2pPolicy.Decision.Allowed -> delegate?.onLoadRequest(
                engineSession,
                decision.normalizedUrl,
                lastUri,
                hasUserGesture,
                isSameDomain,
                isRedirect,
                isDirectNavigation,
                isSubframeRequest
            )
            is I2pPolicy.Decision.Blocked -> RequestInterceptor.InterceptionResponse.Content(
                data = LocalHtmlPages.buildBlockedUrlHtml(decision.rawTarget, decision.message),
                mimeType = "text/html",
                encoding = "UTF-8"
            )
        }
    }
}
