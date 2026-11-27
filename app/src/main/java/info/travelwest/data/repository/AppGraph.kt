package info.travelwest.data.repository

import android.content.Context
import info.travelwest.AppConstants
import info.travelwest.data.api.RouteApiService
import info.travelwest.data.api.TimetableApiService
import info.travelwest.data.api.TravelWestService
import info.travelwest.data.api.appJson
import info.travelwest.data.local.AppDatabase
import info.travelwest.data.local.AppPreferences
import info.travelwest.data.local.WidgetPreferences
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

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
