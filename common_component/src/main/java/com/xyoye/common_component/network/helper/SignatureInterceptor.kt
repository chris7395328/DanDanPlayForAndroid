package com.xyoye.common_component.network.helper

import com.xyoye.common_component.base.app.BaseApplication
import com.xyoye.common_component.utils.SecurityHelper
import okhttp3.Interceptor
import okhttp3.Response


/**
 *    author: xyoye1997@outlook.com
 *    time  : 2025/1/21
 *    desc  : 签名验证拦截器
 */
class SignatureInterceptor : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val oldRequest = chain.request()
        // 非官方签名包无法从 libsecurity.so 获取官方签名，跳过以避免空指针及污染开发者凭证请求头
        if (SecurityHelper.getInstance().isOfficialApplication != true) {
            return chain.proceed(oldRequest)
        }

        val signatureMap = SecurityHelper.getInstance().getSignatureMap(
            oldRequest.url.encodedPath,
            BaseApplication.getAppContext()
        )
        if (signatureMap.isNullOrEmpty()) {
            return chain.proceed(oldRequest)
        }

        val newRequest = oldRequest.newBuilder()
        signatureMap.forEach {
            newRequest.header(it.key, it.value ?: "")
        }

        return chain.proceed(newRequest.build())
    }
}