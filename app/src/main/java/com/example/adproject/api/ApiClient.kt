package com.example.adproject.api

import com.example.adproject.BuildConfig
import okhttp3.Interceptor
import okhttp3.JavaNetCookieJar
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.net.CookieManager
import java.net.CookiePolicy
import java.util.concurrent.TimeUnit

object ApiClient {

    // 现有本地默认地址（保持不变，给其它功能继续用）
    private const val DEFAULT_BASE_URL = "http://10.0.2.2:8080/student/"
    private var baseUrl: String = BuildConfig.BASE_URL.ifBlank { DEFAULT_BASE_URL }

    // ✅ 新增：云端地址（注意末尾一定要以 / 结尾）
    private const val DEFAULT_CLOUD_BASE_URL =
        "http://adproject-backend.southeastasia.cloudapp.azure.com/student/"
    private val cloudBaseUrl: String =
        (try { BuildConfig::class.java.getField("CLOUD_BASE_URL").get(null) as? String } catch (_: Exception) { null })
            ?.takeIf { it.isNotBlank() }
            ?: DEFAULT_CLOUD_BASE_URL

    private val cookieManager = CookieManager().apply { setCookiePolicy(CookiePolicy.ACCEPT_ALL) }

    @Volatile private var authToken: String? = null
    fun updateAuthToken(token: String?) { authToken = token }

    private val logging = HttpLoggingInterceptor().apply {
        level = if (BuildConfig.DEBUG) HttpLoggingInterceptor.Level.BODY
        else HttpLoggingInterceptor.Level.NONE
    }

    private val headerInterceptor = Interceptor { chain ->
        val b = chain.request().newBuilder()
            .header("Accept", "application/json")
            .header("User-Agent", "ADProject/1.0 (Android)")
        authToken?.let { b.header("Authorization", "Bearer $it") }
        chain.proceed(b.build())
    }

    private fun buildClient(): OkHttpClient =
        OkHttpClient.Builder()
            .cookieJar(JavaNetCookieJar(cookieManager))
            .addInterceptor(headerInterceptor)
            .addInterceptor(logging)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()

    private fun buildRetrofit(client: OkHttpClient, baseUrl: String): Retrofit =
        Retrofit.Builder()
            .baseUrl(if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/")
            .addConverterFactory(GsonConverterFactory.create())
            .client(client)
            .build()

    // 原来的全局 api（本地/默认），其它页面都继续用这个
    @Volatile private var okHttp: OkHttpClient = buildClient()
    @Volatile private var retrofit: Retrofit = buildRetrofit(okHttp, baseUrl)
    @Volatile lateinit var api: ApiService
        private set

    // ✅ 新增：专供 Recommend 用的云端 api，不影响其它页面
    val cloudApi: ApiService by lazy {
        buildRetrofit(buildClient(), cloudBaseUrl).create(ApiService::class.java)
    }

    init { api = retrofit.create(ApiService::class.java) }

    fun clearCookies() { try { cookieManager.cookieStore.removeAll() } catch (_: Exception) {} }

    @Synchronized
    fun switchBaseUrl(newBaseUrl: String) {
        baseUrl = if (newBaseUrl.endsWith("/")) newBaseUrl else "$newBaseUrl/"
        okHttp = buildClient()
        retrofit = buildRetrofit(okHttp, baseUrl)
        api = retrofit.create(ApiService::class.java)
    }

    @Synchronized
    fun rebuild() {
        okHttp = buildClient()
        retrofit = buildRetrofit(okHttp, baseUrl)
        api = retrofit.create(ApiService::class.java)
    }
}
