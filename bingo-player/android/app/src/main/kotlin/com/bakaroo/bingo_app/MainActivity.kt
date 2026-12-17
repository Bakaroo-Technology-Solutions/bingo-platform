package com.bakaroo.bingo_app

import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel
import android.content.Intent
import android.content.ActivityNotFoundException
import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.pm.PackageManager
import android.os.Build
import android.net.Uri
import com.android.installreferrer.api.InstallReferrerClient
import com.android.installreferrer.api.InstallReferrerStateListener
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper

class MainActivity : FlutterActivity() {
    private var notificationPermissionResult: MethodChannel.Result? = null
    private val toneHandler = Handler(Looper.getMainLooper())
    private var activeTone: ToneGenerator? = null
    private var toneRelease: Runnable? = null
    private var notificationChannel: MethodChannel? = null
    private var pendingNotificationTap: Map<String, String>? = null

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "bingo_player/external_links")
            .setMethodCallHandler { call, result ->
                when (call.method) {
                    "open" -> {
                        val uri = (call.arguments as? String)?.let(Uri::parse)
                        if (uri == null || uri.scheme !in listOf("https", "http")) {
                            result.error("invalid_url", "Only HTTP and HTTPS links can be opened.", null)
                            return@setMethodCallHandler
                        }
                        try {
                            startActivity(Intent(Intent.ACTION_VIEW, uri))
                            result.success(null)
                        } catch (_: ActivityNotFoundException) {
                            result.error("open_failed", "No app can open this link.", null)
                        }
                    }
                    "share" -> {
                        val args = call.arguments as? Map<*, *>
                        val text = args?.get("text")?.toString().orEmpty()
                        val subject = args?.get("subject")?.toString().orEmpty()
                        if (text.isBlank()) {
                            result.error("invalid_message", "Share text is required.", null)
                        } else {
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, text)
                                putExtra(Intent.EXTRA_SUBJECT, subject)
                            }
                            startActivity(Intent.createChooser(intent, subject))
                            result.success(null)
                        }
                    }
                    "getInstallReferralCode" -> readInstallReferralCode(result)
                    else -> result.notImplemented()
                }
            }
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "bingo_player/notifications")
            .setMethodCallHandler { call, result ->
                when (call.method) {
                    "getTimeZoneId" -> result.success(java.util.TimeZone.getDefault().id)
                    "notificationPermissionGranted" -> result.success(
                        Build.VERSION.SDK_INT < 33 ||
                            (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED &&
                                androidx.core.app.NotificationManagerCompat.from(this).areNotificationsEnabled())
                    )
                    "playSound" -> {
                        val win = (call.arguments as? Map<*, *>)?.get("win") == true
                        playGameTone(win)
                        result.success(null)
                    }
                    "stopSound" -> {
                        stopGameTone()
                        result.success(null)
                    }
                    "requestPermission" -> {
                        if (Build.VERSION.SDK_INT < 33 ||
                            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
                            result.success(true)
                        } else {
                            notificationPermissionResult = result
                            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7001)
                        }
                    }
                    "show" -> {
                        val args = call.arguments as? Map<*, *>
                        val title = args?.get("title")?.toString().orEmpty()
                        val body = args?.get("body")?.toString().orEmpty()
                        val id = (args?.get("id") as? Number)?.toInt() ?: 7002
                        if (title.isBlank() || body.isBlank()) {
                            result.error("invalid_notification", "Notification title and body are required.", null)
                        } else {
                            result.success(showPlayerNotification(title, body, id))
                        }
                    }
                    "showRemote" -> {
                        val args = call.arguments as? Map<*, *>
                        val title = args?.get("title")?.toString().orEmpty()
                        val body = args?.get("body")?.toString().orEmpty()
                        val id = (args?.get("id") as? Number)?.toInt() ?: 7003
                        val category = args?.get("category")?.toString().orEmpty()
                        val deepLink = safeNotificationLink(args?.get("deepLink")?.toString())
                        if (title.isBlank() || body.isBlank()) result.error("invalid_notification", "Notification title and body are required.", null)
                        else result.success(showPlayerNotification(title, body, id, remoteChannelFor(category), deepLink, id))
                    }
                    "getPendingNotificationTap" -> {
                        result.success(pendingNotificationTap)
                        pendingNotificationTap = null
                    }
                    else -> result.notImplemented()
                }
            }
        notificationChannel = MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "bingo_player/notifications")
        createPlayerNotificationChannels()
        handleNotificationTap(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationTap(intent)
    }

    private fun handleNotificationTap(intent: Intent?) {
        val rawLink = intent?.getStringExtra("notification_deep_link") ?: return
        val deepLink = safeNotificationLink(rawLink) ?: return
        val data = mapOf("deepLink" to deepLink, "notificationId" to (intent?.getStringExtra("notification_id") ?: ""))
        pendingNotificationTap = data
        notificationChannel?.invokeMethod("notificationTap", data)
        intent?.removeExtra("notification_deep_link")
        intent?.removeExtra("notification_id")
    }

    private fun createPlayerNotificationChannels() {
        if (Build.VERSION.SDK_INT < 26) return
        val manager = getSystemService(NotificationManager::class.java)
        listOf(
            "bingo_game_alerts" to "Bingo game alerts",
            "bingo_financial_updates" to "Financial updates",
            "bingo_claim_prizes" to "Win claims and prizes",
            "bingo_account_security" to "Account and security",
            "bingo_game_reminders" to "Game reminders",
            "bingo_support" to "Support",
            "bingo_announcements" to "Announcements",
        ).forEach { (id, name) -> if (manager.getNotificationChannel(id) == null) manager.createNotificationChannel(NotificationChannel(id, name, NotificationManager.IMPORTANCE_DEFAULT)) }
    }

    private fun remoteChannelFor(category: String): String = when (category) {
        "DEPOSIT", "WITHDRAWAL", "WALLET" -> "bingo_financial_updates"
        "WIN_CLAIM", "PRIZE" -> "bingo_claim_prizes"
        "ACCOUNT", "SECURITY" -> "bingo_account_security"
        "GAME", "PRIVATE_GAME" -> "bingo_game_reminders"
        "SUPPORT" -> "bingo_support"
        else -> "bingo_announcements"
    }

    private fun safeNotificationLink(value: String?): String? {
        if (value.isNullOrBlank()) return "/messages"
        if (!value.startsWith("/") || value.startsWith("//") || value.contains("\\") || value.contains("\r") || value.contains("\n")) return "/messages"
        return value
    }

    private fun readInstallReferralCode(result: MethodChannel.Result) {
        val client = InstallReferrerClient.newBuilder(this).build()
        try {
            client.startConnection(object : InstallReferrerStateListener {
                override fun onInstallReferrerSetupFinished(responseCode: Int) {
                    if (responseCode != InstallReferrerClient.InstallReferrerResponse.OK) {
                        client.endConnection()
                        result.success(null)
                        return
                    }
                    try {
                        val referrer = client.installReferrer.installReferrer
                        val code = Uri.parse("https://bingo.bakaroo.com/?$referrer")
                            .getQueryParameter("referral_code")
                            ?.takeIf { it.matches(Regex("^[A-Za-z0-9]{6}$")) }
                        client.endConnection()
                        result.success(code)
                    } catch (_: Exception) {
                        client.endConnection()
                        result.success(null)
                    }
                }

                override fun onInstallReferrerServiceDisconnected() {
                    client.endConnection()
                    result.success(null)
                }
            })
        } catch (_: Exception) {
            client.endConnection()
            result.success(null)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 7001) {
            notificationPermissionResult?.success(grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED)
            notificationPermissionResult = null
        }
    }

    private fun showPlayerNotification(title: String, body: String, id: Int, requestedChannelId: String = "bingo_game_alerts", deepLink: String? = null, notificationId: Int = id): Boolean {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        val manager = getSystemService(NotificationManager::class.java)
        val channelId = requestedChannelId
        if (Build.VERSION.SDK_INT >= 26 && manager.getNotificationChannel(channelId) == null) {
            manager.createNotificationChannel(NotificationChannel(channelId, "Bingo game alerts", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channelId) else Notification.Builder(this)
        val openApp = PendingIntent.getActivity(
            this,
            id,
                Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    if (deepLink != null) {
                        putExtra("notification_deep_link", deepLink)
                        putExtra("notification_id", notificationId.toString())
                    }
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = builder
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .build()
        manager.notify(id, notification)
        return true
    }

    private fun playGameTone(win: Boolean) {
        stopGameTone()
        val tone = ToneGenerator(AudioManager.STREAM_MUSIC, 72)
        activeTone = tone
        tone.startTone(if (win) ToneGenerator.TONE_PROP_ACK else ToneGenerator.TONE_PROP_BEEP, if (win) 320 else 150)
        val release = Runnable {
            if (activeTone === tone) {
                tone.release()
                activeTone = null
                toneRelease = null
            }
        }
        toneRelease = release
        toneHandler.postDelayed(release, if (win) 360 else 190)
    }

    private fun stopGameTone() {
        toneRelease?.let(toneHandler::removeCallbacks)
        toneRelease = null
        activeTone?.let { tone ->
            tone.stopTone()
            tone.release()
        }
        activeTone = null
    }

    override fun onDestroy() {
        stopGameTone()
        super.onDestroy()
    }
}
