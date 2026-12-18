package app.plainoss.babymonitor.net

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp

fun platformHttpClient(): HttpClient = HttpClient(OkHttp)
