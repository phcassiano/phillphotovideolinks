package br.cardex.app.data.recognition.remote

import br.cardex.app.domain.model.RecognitionOutcome
import br.cardex.app.domain.recognition.VehicleRecognitionProvider
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * Envia a imagem JÁ TRATADA para o backend próprio. O app não guarda nenhuma
 * chave de API: a autenticação com provedores de IA acontece no servidor.
 */
class RemoteVehicleRecognitionProvider(
    baseUrl: String,
    private val isOnline: () -> Boolean,
    client: OkHttpClient = defaultClient(),
) : VehicleRecognitionProvider {

    override val id: String = "remote"

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true }

    private val api: RecognitionApi = Retrofit.Builder()
        .baseUrl(if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/")
        .client(client)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(RecognitionApi::class.java)

    override suspend fun recognize(sanitizedJpeg: File, clientScanId: String): RecognitionOutcome {
        if (!isOnline()) return RecognitionOutcome.Offline
        val text = "text/plain".toMediaType()
        return try {
            val dto = api.recognize(
                image = MultipartBody.Part.createFormData(
                    "image", "scan.jpg", sanitizedJpeg.asRequestBody("image/jpeg".toMediaType()),
                ),
                locale = "pt-BR".toRequestBody(text),
                country = "BR".toRequestBody(text),
                clientScanId = clientScanId.toRequestBody(text),
            )
            RecognitionMapper.toOutcome(dto, clientScanId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpException) {
            mapHttpError(e)
        } catch (e: SocketTimeoutException) {
            RecognitionOutcome.Timeout
        } catch (e: InterruptedIOException) {
            // OkHttp sinaliza callTimeout como InterruptedIOException("timeout").
            RecognitionOutcome.Timeout
        } catch (e: UnknownHostException) {
            RecognitionOutcome.Offline
        } catch (e: ConnectException) {
            RecognitionOutcome.Offline
        } catch (e: IOException) {
            RecognitionOutcome.ServerError(null, e.message)
        } catch (e: kotlinx.serialization.SerializationException) {
            RecognitionOutcome.ServerError(null, "Resposta inválida do servidor")
        }
    }

    private fun mapHttpError(e: HttpException): RecognitionOutcome {
        val body = runCatching { e.response()?.errorBody()?.string() }.getOrNull()
        val error = body?.let { runCatching { json.decodeFromString<ErrorDto>(it) }.getOrNull() }
        return when (error?.error) {
            "multiple_vehicles" -> RecognitionOutcome.MultipleVehicles
            "no_vehicle" -> RecognitionOutcome.NoVehicle
            else -> RecognitionOutcome.ServerError(e.code(), error?.message)
        }
    }

    companion object {
        const val CLIENT_TOKEN_HEADER = "X-CarDex-Client"

        /**
         * A identificação por IA leva alguns segundos (às vezes ~30 s), então a leitura
         * tem folga. [clientToken] vazio = nenhum cabeçalho extra.
         */
        fun defaultClient(clientToken: String = ""): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .callTimeout(70, TimeUnit.SECONDS)
            .apply {
                if (clientToken.isNotBlank()) {
                    addInterceptor { chain ->
                        chain.proceed(chain.request().newBuilder().header(CLIENT_TOKEN_HEADER, clientToken).build())
                    }
                }
            }
            .build()
    }
}
