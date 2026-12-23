package com.hk1box.tgtv.tg

import android.content.Context
import android.os.Build
import android.util.Log
import com.hk1box.tgtv.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class TgException(val error: TdApi.Error) : IOException("${error.code}: ${error.message}")

/**
 * Single TDLib client for the whole app. Keeps the authorization state and a cache of
 * chats (kept current from updates, as TDLib requires for chat lists).
 */
object Tg {
    private const val TAG = "Tg"

    /** Bytes kept in the TDLib file cache (videos watched / partly watched). */
    const val CACHE_LIMIT = 4L shl 30

    private lateinit var appContext: Context
    @Volatile private var client: Client? = null

    private val _auth = MutableStateFlow<TdApi.AuthorizationState?>(null)
    val auth: StateFlow<TdApi.AuthorizationState?> = _auth

    /** Last error from a login step, shown on the login screen. */
    val authError = MutableStateFlow<String?>(null)

    val chats = ConcurrentHashMap<Long, TdApi.Chat>()
    /** Bumped whenever [chats] changes, so screens can re-read it. */
    val chatsVersion = MutableStateFlow(0L)

    @Volatile var myUserId = 0L
        private set

    val configured: Boolean get() = BuildConfig.TG_API_ID != 0 && BuildConfig.TG_API_HASH.isNotEmpty()

    fun init(context: Context) {
        appContext = context.applicationContext
        if (!configured) return
        try {
            Client.execute(TdApi.SetLogVerbosityLevel(1))
        } catch (e: Throwable) {
            Log.w(TAG, "log level", e)
        }
        start()
    }

    private fun start() {
        if (client != null) return
        client = Client.create({ onUpdate(it) }, { Log.e(TAG, "update handler", it) }, { Log.e(TAG, "result handler", it) })
    }

    // ---- requests ----

    @Suppress("UNCHECKED_CAST")
    suspend fun <T : TdApi.Object> send(f: TdApi.Function<T>): T = suspendCancellableCoroutine { c ->
        val cl = client ?: return@suspendCancellableCoroutine c.resumeWithException(IOException("TDLib not running"))
        cl.send(f) { r ->
            if (r is TdApi.Error) c.resumeWithException(TgException(r)) else c.resume(r as T)
        }
    }

    /** Blocking variant for player threads. */
    @Suppress("UNCHECKED_CAST")
    fun <T : TdApi.Object> sendSync(f: TdApi.Function<T>, timeoutMs: Long = 15_000): T {
        val cl = client ?: throw IOException("TDLib not running")
        val latch = CountDownLatch(1)
        var result: TdApi.Object? = null
        cl.send(f) { r -> result = r; latch.countDown() }
        if (!latch.await(timeoutMs, TimeUnit.MILLISECONDS)) throw IOException("TDLib timeout: ${f.javaClass.simpleName}")
        val r = result
        if (r is TdApi.Error) throw TgException(r)
        return r as T
    }

    fun sendAsync(f: TdApi.Function<*>) {
        client?.send(f) { r -> if (r is TdApi.Error) Log.w(TAG, "${f.javaClass.simpleName}: ${r.message}") }
    }

    // ---- login ----

    fun checkPassword(password: String) {
        authError.value = null
        client?.send(TdApi.CheckAuthenticationPassword(password)) { r ->
            if (r is TdApi.Error) authError.value = r.message
        }
    }

    fun logOut() = sendAsync(TdApi.LogOut())

    // ---- updates ----

    private fun onUpdate(o: TdApi.Object) {
        when (o) {
            is TdApi.UpdateAuthorizationState -> onAuth(o.authorizationState)
            is TdApi.UpdateNewChat -> { chats[o.chat.id] = o.chat; bump() }
            is TdApi.UpdateChatTitle -> chats[o.chatId]?.let { synchronized(it) { it.title = o.title }; bump() }
            is TdApi.UpdateChatPhoto -> chats[o.chatId]?.let { synchronized(it) { it.photo = o.photo }; bump() }
            is TdApi.UpdateChatLastMessage -> chats[o.chatId]?.let {
                synchronized(it) { it.lastMessage = o.lastMessage; it.positions = o.positions }
                bump()
            }
            is TdApi.UpdateChatPosition -> chats[o.chatId]?.let { synchronized(it) { setPosition(it, o.position) }; bump() }
            is TdApi.UpdateChatAddedToList, is TdApi.UpdateChatRemovedFromList -> bump()
            else -> {}
        }
    }

    private fun setPosition(chat: TdApi.Chat, p: TdApi.ChatPosition) {
        val keep = chat.positions.filter { it.list.constructor != p.list.constructor }
        chat.positions = (if (p.order != 0L) keep + p else keep).toTypedArray()
    }

    private fun bump() { chatsVersion.value = chatsVersion.value + 1 }

    private fun onAuth(s: TdApi.AuthorizationState) {
        Log.i(TAG, "auth: ${s.javaClass.simpleName}")
        when (s) {
            is TdApi.AuthorizationStateWaitTdlibParameters -> sendParameters()
            // QR login only: as soon as TDLib asks for a phone number, ask for a QR link instead.
            is TdApi.AuthorizationStateWaitPhoneNumber -> client?.send(TdApi.RequestQrCodeAuthentication(LongArray(0))) { r ->
                if (r is TdApi.Error) authError.value = r.message
            }
            is TdApi.AuthorizationStateReady -> onReady()
            is TdApi.AuthorizationStateClosed -> {
                client = null
                chats.clear(); myUserId = 0; bump()
                start() // after log out: a fresh client starts a new QR login
            }
            else -> {}
        }
        _auth.value = s
    }

    private fun sendParameters() {
        val dir = File(appContext.filesDir, "tdlib")
        val p = TdApi.SetTdlibParameters().apply {
            useTestDc = false
            databaseDirectory = dir.absolutePath
            filesDirectory = File(dir, "files").absolutePath
            databaseEncryptionKey = ByteArray(0)
            useFileDatabase = true
            useChatInfoDatabase = true
            useMessageDatabase = true
            useSecretChats = false
            apiId = BuildConfig.TG_API_ID
            apiHash = BuildConfig.TG_API_HASH
            systemLanguageCode = Locale.getDefault().language.ifEmpty { "en" }
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
            systemVersion = "Android ${Build.VERSION.RELEASE}"
            applicationVersion = BuildConfig.VERSION_NAME
        }
        client?.send(p) { r -> if (r is TdApi.Error) authError.value = r.message }
    }

    private fun onReady() {
        authError.value = null
        client?.send(TdApi.GetMe()) { r ->
            if (r is TdApi.User) {
                myUserId = r.id
                sendAsync(TdApi.CreatePrivateChat(r.id, false)) // make sure Saved Messages is known
                bump()
            }
        }
        // Keep the file cache bounded.
        sendAsync(TdApi.OptimizeStorage().apply {
            size = CACHE_LIMIT
            ttl = 30 * 24 * 3600
            count = -1
            immunityDelay = 3600
            fileTypes = arrayOf()
            chatIds = LongArray(0)
            excludeChatIds = LongArray(0)
            returnDeletedFileStatistics = false
            chatLimit = 0
        })
    }
}
