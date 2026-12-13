package com.vivid.app.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.vivid.app.data.local.dao.ChatDao
import com.vivid.app.data.local.dao.HashtagDao
import com.vivid.app.data.local.dao.MessageDao
import com.vivid.app.data.local.dao.PostDao
import com.vivid.app.data.local.dao.ReelDao
import com.vivid.app.data.local.dao.StoryDao
import com.vivid.app.data.local.dao.UserDao
import com.vivid.app.data.local.entity.ChatEntity
import com.vivid.app.data.local.entity.HashtagEntity
import com.vivid.app.data.local.entity.MessageEntity
import com.vivid.app.data.local.entity.PostEntity
import com.vivid.app.data.local.entity.ReelEntity
import com.vivid.app.data.local.entity.StoryEntity
import com.vivid.app.data.local.entity.UserEntity

@Database(
    entities = [
        UserEntity::class,
        PostEntity::class,
        ChatEntity::class,
        MessageEntity::class,
        StoryEntity::class,
        ReelEntity::class,
        HashtagEntity::class
    ],
    version = 14,
    // Exportar el esquema JSON en cada build (app/schemas/) permite validar
    // migraciones con MigrationTestHelper y detectar cambios accidentales
    // de esquema ANTES de que un usuario con datos viejos sufra un crash.
    exportSchema = true
)
abstract class VividDatabase : RoomDatabase() {
    abstract fun userDao(): UserDao
    abstract fun postDao(): PostDao
    abstract fun chatDao(): ChatDao
    abstract fun messageDao(): MessageDao
    abstract fun storyDao(): StoryDao
    abstract fun reelDao(): ReelDao
    abstract fun hashtagDao(): HashtagDao

    companion object {
        const val VERSION = 14
        const val NAME = "vivid_database"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN imageUrl TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE messages ADD COLUMN imageKey TEXT NOT NULL DEFAULT ''")
            }
        }
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN isDelivered INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE messages ADD COLUMN voiceUrl TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE messages ADD COLUMN voiceKey TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE messages ADD COLUMN voiceDurationMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE messages ADD COLUMN replyToStoryId TEXT NOT NULL DEFAULT ''")
            }
        }
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Expandir tabla de posts cacheados con columnas de B2/música
                db.execSQL("ALTER TABLE posts ADD COLUMN storageKey TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE posts ADD COLUMN videoUrl TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE posts ADD COLUMN thumbnailUrl TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE posts ADD COLUMN isVideo INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE posts ADD COLUMN musicTitle TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE posts ADD COLUMN musicArtist TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE posts ADD COLUMN musicAssetFile TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE posts ADD COLUMN musicUrl TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE posts ADD COLUMN musicStorageKey TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE posts ADD COLUMN cachedAt INTEGER NOT NULL DEFAULT 0")
                // Crear tabla de stories cacheadas
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS stories (
                        id TEXT NOT NULL PRIMARY KEY,
                        userId TEXT NOT NULL DEFAULT '',
                        username TEXT NOT NULL DEFAULT '',
                        avatarUrl TEXT NOT NULL DEFAULT '',
                        avatarBase64 TEXT NOT NULL DEFAULT '',
                        mediaUrl TEXT NOT NULL DEFAULT '',
                        mediaBase64 TEXT NOT NULL DEFAULT '',
                        videoUrl TEXT NOT NULL DEFAULT '',
                        thumbnailUrl TEXT NOT NULL DEFAULT '',
                        type TEXT NOT NULL DEFAULT 'photo',
                        caption TEXT NOT NULL DEFAULT '',
                        createdAt INTEGER NOT NULL DEFAULT 0,
                        expiresAt INTEGER NOT NULL DEFAULT 0,
                        isPrivate INTEGER NOT NULL DEFAULT 0,
                        storageKey TEXT NOT NULL DEFAULT '',
                        viewersCount INTEGER NOT NULL DEFAULT 0,
                        cachedAt INTEGER NOT NULL DEFAULT 0
                    )
                """.trimIndent())
                // Crear tabla de reels cacheados
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS reels (
                        id TEXT NOT NULL PRIMARY KEY,
                        userId TEXT NOT NULL DEFAULT '',
                        username TEXT NOT NULL DEFAULT '',
                        userAvatar TEXT NOT NULL DEFAULT '',
                        videoUrl TEXT NOT NULL DEFAULT '',
                        thumbnailUrl TEXT NOT NULL DEFAULT '',
                        caption TEXT NOT NULL DEFAULT '',
                        likes INTEGER NOT NULL DEFAULT 0,
                        commentsCount INTEGER NOT NULL DEFAULT 0,
                        timestamp INTEGER NOT NULL DEFAULT 0,
                        isPrivate INTEGER NOT NULL DEFAULT 0,
                        storageKey TEXT NOT NULL DEFAULT '',
                        cachedAt INTEGER NOT NULL DEFAULT 0
                    )
                """.trimIndent())
            }
        }
        /**
         * v4 → v5: caché de mensajes/chats.
         * - messages: columna reaction (emoji del mensaje)
         * - chats: columnas lastMessageSenderId, lastMessageType, avatarBase64, cachedAt
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN reaction TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE chats ADD COLUMN lastMessageSenderId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE chats ADD COLUMN lastMessageType TEXT NOT NULL DEFAULT 'text'")
                db.execSQL("ALTER TABLE chats ADD COLUMN avatarBase64 TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE chats ADD COLUMN cachedAt INTEGER NOT NULL DEFAULT 0")
            }
        }
        /**
         * v5 → v6: expiración de la URL firmada de cada reel.
         * Permite reutilizar la URL firmada cacheadada mientras siga vigente
         * (evita re-firmar con B2 en cada apertura de la app) y conservar el
         * acierto del caché de video de ExoPlayer entre sesiones.
         */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE reels ADD COLUMN videoUrlExpiresAt INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN lastEditedAt INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * v7 → v8: hashtags.
         * - posts: columna hashtags (tags serializados ",tag1,tag2," para el
         *   fallback offline de Explorar).
         * - hashtags: catálogo de tags descubiertos en posts públicos con su
         *   count y última vez visto (chips de Explorar offline).
         */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE posts ADD COLUMN hashtags TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS hashtags (
                        tag TEXT NOT NULL PRIMARY KEY,
                        count INTEGER NOT NULL,
                        lastSeenAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * v8 → v9: audiencia cacheada por post.
         * - posts: columna visibility ("public" | "friends") para que el
         *   fallback offline del buscador inteligente no descubra contenido
         *   "solo amigos" (mismo criterio que Explorar). Las filas cacheadas
         *   antes de esta migración quedan como "public"; el feed las
         *   refresca con el valor real en la siguiente carga.
         */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE posts ADD COLUMN visibility TEXT NOT NULL DEFAULT 'public'")
            }
        }

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE posts ADD COLUMN altText TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE posts ADD COLUMN archived INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * v11 → v12: mensajes temporales/encuestas/nombre en grupos y
         * audiencia de stories.
         * - messages: expiresAt (TTL), pollQuestion/pollOptionA/pollOptionB
         *   (encuestas de chat) y senderName (remitente visible en grupos).
         * - stories: audience ("public" | "close_friends").
         */
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN expiresAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE messages ADD COLUMN pollQuestion TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE messages ADD COLUMN pollOptionA TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE messages ADD COLUMN pollOptionB TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE messages ADD COLUMN senderName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE stories ADD COLUMN audience TEXT NOT NULL DEFAULT 'public'")
            }
        }

        /**
         * v12 → v13: respuestas citadas en mensajes.
         * - messages: replyToId, replyPreview, replySenderName.
         */
        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN replyToId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE messages ADD COLUMN replyPreview TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE messages ADD COLUMN replySenderName TEXT NOT NULL DEFAULT ''")
            }
        }

        /**
         * v13 → v14: carrusel, vista única, encuestas de 4 y organización de chats.
         * - posts: imagesJson (URLs extra del carrusel como JSON array).
         * - messages: viewOnce, pollOptionC/pollOptionD.
         * - chats: pinned/muted/archived (solo local).
         */
        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE posts ADD COLUMN imagesJson TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE messages ADD COLUMN viewOnce INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE messages ADD COLUMN pollOptionC TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE messages ADD COLUMN pollOptionD TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE chats ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE chats ADD COLUMN muted INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE chats ADD COLUMN archived INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** Contiguous 1 → VERSION chain. Used by Hilt and by migration tests. */
        val ALL_MIGRATIONS: Array<Migration> = arrayOf(
            MIGRATION_1_2,
            MIGRATION_2_3,
            MIGRATION_3_4,
            MIGRATION_4_5,
            MIGRATION_5_6,
            MIGRATION_6_7,
            MIGRATION_7_8,
            MIGRATION_8_9,
            MIGRATION_9_10,
            MIGRATION_10_11,
            MIGRATION_11_12,
            MIGRATION_12_13,
            MIGRATION_13_14
        )
    }
}
