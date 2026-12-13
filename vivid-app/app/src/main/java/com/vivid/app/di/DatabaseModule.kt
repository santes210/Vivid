package com.vivid.app.di

import android.content.Context
import androidx.room.Room
import com.vivid.app.data.local.VividDatabase
import com.vivid.app.data.local.dao.ChatDao
import com.vivid.app.data.local.dao.HashtagDao
import com.vivid.app.data.local.dao.MessageDao
import com.vivid.app.data.local.dao.PostDao
import com.vivid.app.data.local.dao.ReelDao
import com.vivid.app.data.local.dao.StoryDao
import com.vivid.app.data.local.dao.UserDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): VividDatabase {
        return Room.databaseBuilder(
            context,
            VividDatabase::class.java,
            VividDatabase.NAME
        )
            .addMigrations(*VividDatabase.ALL_MIGRATIONS)
            // Downgrade (installing an older APK over a newer schema) still
            // wipes local cache — there is no safe reverse migration. Forward
            // upgrades MUST go through ALL_MIGRATIONS so chat history survives.
            // Room 2.8: la sobrecarga sin args está deprecada; false conserva
            // exactamente la semántica anterior (solo tablas gestionadas).
            .fallbackToDestructiveMigrationOnDowngrade(false)
            .build()
    }

    @Provides
    fun provideUserDao(db: VividDatabase): UserDao = db.userDao()

    @Provides
    fun providePostDao(db: VividDatabase): PostDao = db.postDao()

    @Provides
    fun provideChatDao(db: VividDatabase): ChatDao = db.chatDao()

    @Provides
    fun provideMessageDao(db: VividDatabase): MessageDao = db.messageDao()

    @Provides
    fun provideStoryDao(db: VividDatabase): StoryDao = db.storyDao()

    @Provides
    fun provideReelDao(db: VividDatabase): ReelDao = db.reelDao()

    @Provides
    fun provideHashtagDao(db: VividDatabase): HashtagDao = db.hashtagDao()
}
