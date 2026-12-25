package com.xyoye.common_component.network.helper

import com.xyoye.common_component.config.DevelopConfig
import com.xyoye.common_component.utils.SecurityHelper
import okhttp3.Interceptor
import okhttp3.Response
import okio.ByteString
import java.security.MessageDigest

/**
 *    author: xyoye1997@outlook.com
 *    time  : 2025/1/22
 *    desc  : 开发者凭证拦截器（使用弹弹play开放平台推荐的签名验证模式）
 */
class DeveloperCertificateInterceptor : Interceptor {
    companion object {
        const val HEADER_APP_ID = "X-AppId"
        const val HEADER_APP_SECRET = "X-AppSecret"
        const val HEADER_TIMESTAMP = "X-Timestamp"
        const val HEADER_SIGNATURE = "X-Signature"

        /**
         * 计算弹弹play开放平台签名：base64(sha256(AppId + Timestamp + Path + AppSecret))
         */
        fun buildSignature(
            appId: String,
            timestampSeconds: Long,
            path: String,
            appSecret: String
        ): String {
            val raw = "$appId$timestampSeconds$path$appSecret"
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(raw.toByteArray(Charsets.UTF_8))
            return ByteString.of(*digest).base64()
        }

        /**
         * 构建签名验证模式所需的三个请求头
         */
        fun buildSignatureHeaders(
            appId: String,
            appSecret: String,
            path: String,
            timestampSeconds: Long = System.currentTimeMillis() / 1000L
        ): Map<String, String> {
            return linkedMapOf(
                HEADER_APP_ID to appId,
                HEADER_TIMESTAMP to timestampSeconds.toString(),
                HEADER_SIGNATURE to buildSignature(appId, timestampSeconds, path, appSecret)
            )
        }
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val oldRequest = chain.request()

        // 官方应用，不做处理
        if (SecurityHelper.getInstance().isOfficialApplication == true) {
            return chain.proceed(oldRequest)
        }

        // 优先使用请求自带凭证（如认证弹窗校验时传入），否则读取已保存凭证
        val appId = (oldRequest.header(HEADER_APP_ID)?.takeIf { it.isNotBlank() }
            ?: DevelopConfig.getAppId())?.trim()
        val appSecret = (oldRequest.header(HEADER_APP_SECRET)?.takeIf { it.isNotBlank() }
            ?: DevelopConfig.getAppSecret())?.trim()
        if (appId.isNullOrEmpty() || appSecret.isNullOrEmpty()) {
            return chain.proceed(oldRequest)
        }

        val headers = buildSignatureHeaders(
            appId = appId,
            appSecret = appSecret,
            path = oldRequest.url.encodedPath
        )

        // 移除明文 X-AppSecret，改为签名验证模式避免密钥泄露及 302 跳转透传
        val builder = oldRequest.newBuilder().removeHeader(HEADER_APP_SECRET)
        headers.forEach { (key, value) ->
            builder.header(key, value)
        }
        return chain.proceed(builder.build())
    }
}