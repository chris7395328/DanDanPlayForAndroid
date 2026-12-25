package com.xyoye.common_component.network.helper

import com.xyoye.common_component.config.AppConfig
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Created by xyoye on 2023/5/27.
 */

class BackupDomainInterceptor : Interceptor {
    companion object {
        /**
         * 校验备用域名地址，支持省略默认端口（http:80 / https:443）与可选路径前缀。
         * 返回 null 表示合法，否则返回具体错误提示。
         */
        fun validateBackupDomain(rawUrl: String?): String? {
            val trimmed = rawUrl?.trim().orEmpty()
            if (trimmed.isEmpty()) {
                return "地址保存失败，地址为空"
            }
            if (!trimmed.startsWith("http://", ignoreCase = true) &&
                !trimmed.startsWith("https://", ignoreCase = true)
            ) {
                return "地址保存失败，仅支持 http 或 https 协议"
            }
            if (trimmed.toHttpUrlOrNull() == null) {
                return "地址保存失败，地址格式错误"
            }
            return null
        }

        /**
         * 使用备用域名改写请求 URL，兼容默认端口与反代路径前缀。
         */
        fun rewriteUrl(oldUrl: HttpUrl, backupDomain: String?): HttpUrl {
            val newBaseUrl = backupDomain?.trim()?.toHttpUrlOrNull() ?: return oldUrl
            val builder = oldUrl.newBuilder()
                .scheme(newBaseUrl.scheme)
                .host(newBaseUrl.host)
                .port(newBaseUrl.port)
            val basePrefix = newBaseUrl.encodedPath.trimEnd('/')
            if (basePrefix.isNotEmpty()) {
                builder.encodedPath(basePrefix + oldUrl.encodedPath)
            }
            return builder.build()
        }
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        if (AppConfig.isBackupDomainEnable().not()) {
            return chain.proceed(chain.request())
        }

        val oldRequest = chain.request()
        val newUrl = rewriteUrl(oldRequest.url, AppConfig.getBackupDomain())
        return chain.proceed(oldRequest.newBuilder().url(newUrl).build())
    }
}