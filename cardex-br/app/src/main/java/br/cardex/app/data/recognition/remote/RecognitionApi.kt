package br.cardex.app.data.recognition.remote

import okhttp3.MultipartBody
import okhttp3.RequestBody
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part

interface RecognitionApi {
    @Multipart
    @POST("v1/vehicles/recognize")
    suspend fun recognize(
        @Part image: MultipartBody.Part,
        @Part("locale") locale: RequestBody,
        @Part("country") country: RequestBody,
        @Part("client_scan_id") clientScanId: RequestBody,
    ): RecognizeResponseDto
}
