package com.xyoye.common_component.network.helper

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.security.MessageDigest
import java.util.Base64

class DanDanAuthAndBackupDomainTest {

    @Test
    fun buildSignatureMatchesOfficialFormulaAndOmitsSecretHeader() {
        val appId = "your_app_id"
        val timestamp = 1735660800L
        val path = "/api/v2/comment/123450001"
        val appSecret = "your_app_secret"

        val expected = Base64.getEncoder().encodeToString(
            MessageDigest.getInstance("SHA-256")
                .digest("$appId$timestamp$path$appSecret".toByteArray(Charsets.UTF_8))
        )

        val actual = DeveloperCertificateInterceptor.buildSignature(
            appId = appId,
            timestampSeconds = timestamp,
            path = path,
            appSecret = appSecret
        )
        assertEquals(expected, actual)

        val headers = DeveloperCertificateInterceptor.buildSignatureHeaders(
            appId = appId,
            appSecret = appSecret,
            path = path,
            timestampSeconds = timestamp
        )
        assertEquals(appId, headers[DeveloperCertificateInterceptor.HEADER_APP_ID])
        assertEquals(timestamp.toString(), headers[DeveloperCertificateInterceptor.HEADER_TIMESTAMP])
        assertEquals(expected, headers[DeveloperCertificateInterceptor.HEADER_SIGNATURE])
        assertFalse(headers.containsKey(DeveloperCertificateInterceptor.HEADER_APP_SECRET))
    }

    @Test
    fun validateBackupDomainAcceptsStandardAndCustomPortUrlsAndRejectsInvalidOnes() {
        assertNull(BackupDomainInterceptor.validateBackupDomain("https://danmaku-api.152468.xyz"))
        assertNull(BackupDomainInterceptor.validateBackupDomain("https://danmaku-api.152468.xyz/"))
        assertNull(BackupDomainInterceptor.validateBackupDomain("https://danmaku-api.152468.xyz:443"))
        assertNull(BackupDomainInterceptor.validateBackupDomain("http://139.217.235.62:16001/"))
        assertNull(BackupDomainInterceptor.validateBackupDomain("http://example.com"))
        assertNull(BackupDomainInterceptor.validateBackupDomain("https://example.com/proxy/"))
        assertNull(BackupDomainInterceptor.validateBackupDomain("  https://danmaku-api.152468.xyz  "))

        assertNotNull(BackupDomainInterceptor.validateBackupDomain(""))
        assertNotNull(BackupDomainInterceptor.validateBackupDomain("   "))
        assertNotNull(BackupDomainInterceptor.validateBackupDomain("danmaku-api.152468.xyz"))
        assertNotNull(BackupDomainInterceptor.validateBackupDomain("ftp://example.com"))
        assertNotNull(BackupDomainInterceptor.validateBackupDomain("https://"))
        assertNotNull(BackupDomainInterceptor.validateBackupDomain("http://example.com:99999"))
    }

    @Test
    fun rewriteUrlSupportsDefaultPortCustomPortPathPrefixAndInvalidFallback() {
        val original = "https://api.dandanplay.net/api/v2/comment/123450001?withRelated=true".toHttpUrl()

        assertEquals(
            "https://danmaku-api.152468.xyz/api/v2/comment/123450001?withRelated=true",
            BackupDomainInterceptor.rewriteUrl(original, "https://danmaku-api.152468.xyz").toString()
        )
        assertEquals(
            "http://139.217.235.62:16001/api/v2/comment/123450001?withRelated=true",
            BackupDomainInterceptor.rewriteUrl(original, "http://139.217.235.62:16001/").toString()
        )
        assertEquals(
            "https://example.com/dandan/api/v2/comment/123450001?withRelated=true",
            BackupDomainInterceptor.rewriteUrl(original, "https://example.com/dandan/").toString()
        )
        assertEquals(
            original.toString(),
            BackupDomainInterceptor.rewriteUrl(original, "not-a-valid-url").toString()
        )
    }
}
