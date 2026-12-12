package com.agenticos.app.di

import android.content.Context
import androidx.room.Room
import com.agenticos.app.data.local.AosCacheDao
import com.agenticos.app.data.local.AppDatabase
import com.agenticos.app.data.remote.CsrfInterceptor
import com.agenticos.app.data.remote.PersistentSessionCookieJar
import com.agenticos.app.data.repository.AuthRepositoryImpl
import com.agenticos.app.data.repository.ChatRepositoryImpl
import com.agenticos.app.data.repository.MemoryRepositoryImpl
import com.agenticos.app.data.repository.ModelRepositoryImpl
import com.agenticos.app.data.repository.PersonalityRepositoryImpl
import com.agenticos.app.data.repository.SettingsRepositoryImpl
import com.agenticos.app.data.repository.WorkspaceRepositoryImpl
import com.agenticos.app.domain.repository.AuthRepository
import com.agenticos.app.domain.repository.ChatRepository
import com.agenticos.app.domain.repository.MemoryRepository
import com.agenticos.app.domain.repository.ModelRepository
import com.agenticos.app.domain.repository.PersonalityRepository
import com.agenticos.app.domain.repository.SettingsRepository
import com.agenticos.app.domain.repository.WorkspaceRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Named
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkAndStorageModule {

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    @Provides
    @Singleton
    @Named("standard")
    fun provideStandardOkHttp(
        cookieJar: PersistentSessionCookieJar,
        csrfInterceptor: CsrfInterceptor,
    ): OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .addInterceptor(csrfInterceptor)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    @Provides
    @Singleton
    @Named("streaming")
    fun provideStreamingOkHttp(
        cookieJar: PersistentSessionCookieJar,
        csrfInterceptor: CsrfInterceptor,
    ): OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .addInterceptor(csrfInterceptor)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "agentic_os_cache.db")
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()

    @Provides
    fun provideCacheDao(db: AppDatabase): AosCacheDao = db.cacheDao()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryBindingModule {

    @Binds
    abstract fun bindAuthRepository(impl: AuthRepositoryImpl): AuthRepository

    @Binds
    abstract fun bindChatRepository(impl: ChatRepositoryImpl): ChatRepository

    @Binds
    abstract fun bindModelRepository(impl: ModelRepositoryImpl): ModelRepository

    @Binds
    abstract fun bindMemoryRepository(impl: MemoryRepositoryImpl): MemoryRepository

    @Binds
    abstract fun bindWorkspaceRepository(impl: WorkspaceRepositoryImpl): WorkspaceRepository

    @Binds
    abstract fun bindSettingsRepository(impl: SettingsRepositoryImpl): SettingsRepository

    @Binds
    abstract fun bindPersonalityRepository(impl: PersonalityRepositoryImpl): PersonalityRepository
}
