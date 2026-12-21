package com.xyoye.common_component.network.helper

import android.os.Build
import com.xyoye.common_component.base.app.BaseApplication
import okhttp3.Interceptor
import okhttp3.Response

class WebDavUserAgentInterceptor : Interceptor {
    private val userAgent by lazy {
        val context = BaseApplication.getAppContext()
        val versionName = context.packageManager
            .getPackageInfo(context.packageName, 0)
            .versionName
        "com.xyoye.dandanplay.app.IApplication/$versionName (Linux;Android ${Build.VERSION.RELEASE})"
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
            .newBuilder()
            .header("User-Agent", userAgent)
            .build()
        return chain.proceed(request)
    }
}
