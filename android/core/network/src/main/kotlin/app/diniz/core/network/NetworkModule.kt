package app.diniz.core.network

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.inject.Singleton
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/** Point d'entrée réseau : Retrofit sur l'adresse du serveur, jeton ajouté à chaque requête quand il existe. */
@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {
    @Provides
    @Singleton
    fun json(): Json = Json { ignoreUnknownKeys = true }

    @Provides
    @Singleton
    fun okHttp(tokens: AccessTokenProvider, sessionLost: SessionLostListener): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor { chain ->
            val token = tokens.token()
            // La langue de l'app : le serveur répond dans cette langue (messages, motifs, « Pourquoi » du fil).
            val builder = chain.request().newBuilder().header("Accept-Language", Locale.getDefault().toLanguageTag())
                // Le nom de l'appareil : la liste « Appareils connectés » et l'alerte d'une nouvelle connexion.
                .header("X-Diniz-Device", DEVICE_NAME) // i18n: en-tête technique
            if (token != null) builder.header("Authorization", "Bearer $token") // i18n: en-tête technique
            val response = chain.proceed(builder.build())
            // Un jeton refusé annonce la fin de la session ; sauf la connexion, la récupération et la déconnexion, dont
            // le 401 dit autre chose (identifiants faux, jeton déjà oublié).
            if (response.code == 401 && token != null && !isOwnRefusal(chain.request().url.encodedPath)) {
                sessionLost.onSessionLost()
            }
            response
        }
        // Comme l'iPhone (60 s) : certaines réponses se calculent (vérifier un fichier, registre lent) ; 10 s par
        // défaut coupaient la requête avant la réponse.
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    @Provides
    @Singleton
    fun retrofit(json: Json, client: OkHttpClient): Retrofit = Retrofit.Builder()
        .baseUrl(BuildConfig.API_BASE_URL)
        .client(client)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()
}

/** Les routes dont le 401 ne veut pas dire « session perdue » : se connecter, récupérer son compte, se déconnecter. */
private fun isOwnRefusal(path: String): Boolean =
    path.endsWith("/v1/sessions") || path.endsWith("/v1/sessions/recover") || path.endsWith("/v1/sessions/current") // i18n: chemins techniques

/** « Pixel 8, Android 15 » : le modèle et la version d'Android, en ASCII comme tout en-tête HTTP. */
private val DEVICE_NAME: String by lazy {
    val model = android.os.Build.MODEL.orEmpty().filter { it.code in 32..126 }.trim().ifEmpty { "Android" } // i18n: nom technique
    "$model, Android ${android.os.Build.VERSION.RELEASE}".take(80) // i18n: nom technique
}
