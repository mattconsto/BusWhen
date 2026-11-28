package uk.consto.buswhen.data.repository

import android.content.Context
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import uk.consto.buswhen.AppConstants
import uk.consto.buswhen.data.api.RouteApiService
import uk.consto.buswhen.data.api.TimetableApiService
import uk.consto.buswhen.data.api.TravelWestService
import uk.consto.buswhen.data.api.appJson
import uk.consto.buswhen.data.local.AppDatabase
import uk.consto.buswhen.data.local.AppPreferences
import uk.consto.buswhen.data.local.WidgetPreferences

/** Lightweight manual dependency container shared by the app, workers, and widget. */
object AppGraph {
    @Volatile
    private var repository: TravelRepository? = null
    private val httpClient = OkHttpClient.Builder().build()
    private val jsonConverter = appJson.asConverterFactory(AppConstants.JSON_MEDIA_TYPE.toMediaType())
    private val mainApi =
        Retrofit.Builder()
            .baseUrl(AppConstants.API_BASE_URL)
            .client(httpClient)
            .addConverterFactory(jsonConverter)
            .build()
    private val routeApi =
        Retrofit.Builder()
            .baseUrl(AppConstants.ROUTE_API_BASE_URL)
            .client(httpClient)
            .addConverterFactory(jsonConverter)
            .build()

    fun repository(context: Context): TravelRepository =
        repository ?: synchronized(this) {
            repository ?: TravelRepository(
                context = context.applicationContext,
                database = AppDatabase.get(context),
                service = mainApi.create(TravelWestService::class.java),
                routeApi = routeApi.create(RouteApiService::class.java),
                timetableApi = mainApi.create(TimetableApiService::class.java),
                appPreferences = AppPreferences(context.applicationContext),
                httpClient = httpClient,
            ).also { repository = it }
        }

    fun appPreferences(context: Context): AppPreferences = AppPreferences(context.applicationContext)

    fun widgetPreferences(context: Context): WidgetPreferences = WidgetPreferences(context.applicationContext)
}
