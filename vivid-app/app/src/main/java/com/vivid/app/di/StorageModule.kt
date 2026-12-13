package com.vivid.app.di

import com.google.firebase.auth.FirebaseAuth
import com.vivid.app.BuildConfig
import com.vivid.app.data.storage.StorageProvider
import com.vivid.app.data.storage.WorkerStorageProvider
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Proveedor de [StorageProvider].
 *
 * MODO SEGURO: la app no contiene ninguna credencial de Backblaze B2.
 * Las claves viven como secretos cifrados dentro del Cloudflare Worker, que
 * autentica cada petición con el ID token de Firebase del usuario.
 *
 * La URL del Worker se inyecta en tiempo de compilación:
 *   ./gradlew assembleRelease -PvividWorkerUrl=https://vivid-push.<cuenta>.workers.dev
 * o mediante la variable de entorno VIVID_WORKER_URL en GitHub Actions.
 */
@Module
@InstallIn(SingletonComponent::class)
object StorageModule {

    @Provides
    @Singleton
    fun provideStorageProvider(auth: FirebaseAuth): StorageProvider {
        // Sin WORKER_URL la app no crashea al arrancar: WorkerStorageProvider
        // lanza un IOException claro solo cuando se intenta usar storage/push,
        // y el feed sigue funcionando vía Firestore. En release, CI ya exige
        // la variable (build-apk.yml) antes de compilar.
        return WorkerStorageProvider(
            workerBaseUrl = BuildConfig.WORKER_URL,
            auth = auth
        )
    }
}
