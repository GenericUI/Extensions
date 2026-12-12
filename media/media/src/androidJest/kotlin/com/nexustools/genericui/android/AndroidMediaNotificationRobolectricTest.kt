package com.nexustools.genericui.android

import android.app.Activity
import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ServiceInfo
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.IBinder
import com.nexustools.genericui.component.system.MediaNotification
import com.nexustools.genericui.component.system.MediaNotificationAction
import com.nexustools.genericui.component.system.MediaSessionMetadata
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.mediacontrols.MediaControlAction
import com.nexustools.genericui.tests.android.AndroidHostTestKit
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private class TestMediaLauncherActivity : Activity()

private class TestMediaForegroundService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
}

@JestSuite
val androidMediaNotificationRobolectricSuite: JestSuiteNode = jestSuite("AndroidMediaNotificationRobolectricTest") {
    lateinit var app: Context

    beforeEach {
        MediaExtension.resetProvidersForTest()
        AndroidMediaProvider.install()
        app = AndroidHostTestKit.application()
        AndroidViewHandle.activeContext = app
    }

    afterEach {
        AndroidViewHandle.activeContext = null
        MediaExtension.resetProvidersForTest()
    }

    it("attachToService honors default and explicit foregroundServiceType") {
        val svcController = AndroidHostTestKit.buildService(TestMediaForegroundService::class.java)
        val service = svcController.create().get()
        val notif = MediaNotification()
        try {
            notif.updateMetadata(
                MediaSessionMetadata(title = "Default Type Track", artist = "Artist"),
                durationSeconds = 120.0
            )

            val attachedDefault = AndroidMediaNotificationHost.attachToService(
                notification = notif,
                service = service,
                notificationId = 3101
            )
            expect(attachedDefault).toBe(true)
            expect(notif.isShowing).toBe(true)
            expect(notif.activeNotificationId).toEqual(3101)
            expect(AndroidHostTestKit.lastForegroundNotificationId(service)).toEqual(3101)
            expect(service.foregroundServiceType).toEqual(
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
            expect(AndroidHostTestKit.lastForegroundNotification(service)).toBeNotNull()

            val explicitType = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            val attachedExplicit = AndroidMediaNotificationHost.attachToService(
                notification = notif,
                service = service,
                notificationId = 3102,
                foregroundServiceType = explicitType
            )
            expect(attachedExplicit).toBe(true)
            expect(notif.activeNotificationId).toEqual(3102)
            expect(AndroidHostTestKit.lastForegroundNotificationId(service)).toEqual(3102)
            expect(service.foregroundServiceType).toEqual(explicitType)
        } finally {
            notif.dispose()
            svcController.destroy()
        }
    }

        it("eliminates redundant notify and setMetadata calls on steady-state position ticks") {
            val notif = MediaNotification()
            val impl = notif.internalNativeImpl() as AndroidMediaNotificationImpl
            val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            try {
                notif.updateMetadata(
                    MediaSessionMetadata(title = "Episode 42", artist = "Host", album = "Show"),
                    durationSeconds = 180.0
                )
                notif.updatePlaybackState(
                    isPlaying = true,
                    isBuffering = false,
                    positionSeconds = 10.0,
                    durationSeconds = 180.0
                )
                notif.show(4101)

                val initialNotifyCount = impl.notificationPostCount
                val initialMetaCount = impl.sessionMetadataSetCount
                val initialPbCount = impl.sessionPlaybackStateSetCount
                val baselineMeta = impl.latestMediaMetadata
                expect(initialNotifyCount).toEqual(1)
                expect(initialMetaCount).toEqual(1)
                expect(initialPbCount).toEqual(1)
                expect(baselineMeta).toBeNotNull()
                expect(AndroidHostTestKit.getNotification(nm, 4101)).toBeNotNull()

                // Steady-state 1s position ticks must update PlaybackState only, never notify() or setMetadata().
                for (sec in 11..15) {
                    notif.updatePlaybackState(
                        isPlaying = true,
                        isBuffering = false,
                        positionSeconds = sec.toDouble(),
                        durationSeconds = 180.0
                    )
                }
                expect(impl.notificationPostCount).toEqual(initialNotifyCount)
                expect(impl.sessionMetadataSetCount).toEqual(initialMetaCount)
                expect(impl.sessionPlaybackStateSetCount).toEqual(initialPbCount + 5)
                expect(impl.latestMediaMetadata === baselineMeta).toBe(true)
                expect(impl.latestPlaybackState?.position).toEqual(15_000L)
                expect(impl.latestPlaybackState?.state).toEqual(PlaybackState.STATE_PLAYING)

                // Identical metadata call must not re-post notification or re-emit metadata.
                notif.updateMetadata(
                    MediaSessionMetadata(title = "Episode 42", artist = "Host", album = "Show"),
                    durationSeconds = 180.0
                )
                expect(impl.notificationPostCount).toEqual(initialNotifyCount)
                expect(impl.sessionMetadataSetCount).toEqual(initialMetaCount)

                // Duration change during playback updates session metadata without spamming notify().
                notif.updatePlaybackState(
                    isPlaying = true,
                    isBuffering = false,
                    positionSeconds = 16.0,
                    durationSeconds = 240.0
                )
                expect(impl.notificationPostCount).toEqual(initialNotifyCount)
                expect(impl.sessionMetadataSetCount).toEqual(initialMetaCount + 1)
                expect(impl.latestMediaMetadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)).toEqual(240_000L)

                // Structural changes (play/pause, buffering, metadata, actions, channel) do post notify().
                notif.updatePlaybackState(
                    isPlaying = false,
                    isBuffering = false,
                    positionSeconds = 16.0,
                    durationSeconds = 240.0
                )
                expect(impl.notificationPostCount).toEqual(initialNotifyCount + 1)
                expect(impl.sessionMetadataSetCount).toEqual(initialMetaCount + 1)

                notif.updatePlaybackState(
                    isPlaying = false,
                    isBuffering = true,
                    positionSeconds = 16.0,
                    durationSeconds = 240.0
                )
                expect(impl.notificationPostCount).toEqual(initialNotifyCount + 2)

                notif.updateMetadata(
                    MediaSessionMetadata(title = "Episode 43", artist = "Host", album = "Show"),
                    durationSeconds = 240.0
                )
                expect(impl.notificationPostCount).toEqual(initialNotifyCount + 3)
                expect(impl.sessionMetadataSetCount).toEqual(initialMetaCount + 2)

                notif.setActions(
                    listOf(
                        MediaNotificationAction(
                            id = "play_pause",
                            title = "Play",
                            standardAction = MediaControlAction.PLAY_PAUSE
                        )
                    )
                )
                expect(impl.notificationPostCount).toEqual(initialNotifyCount + 4)

                notif.configureChannel("media_cast_v2", "Casting", "Cast playback")
                expect(impl.notificationPostCount).toEqual(initialNotifyCount + 5)
            } finally {
                notif.dispose()
            }
        }

        it("sets MediaSession sessionActivity pointing to the launch intent") {
            val launcherComponent = ComponentName(app.packageName, TestMediaLauncherActivity::class.java.name)
            val activityInfo = ActivityInfo().apply {
                packageName = app.packageName
                name = TestMediaLauncherActivity::class.java.name
                exported = true
            }
            AndroidHostTestKit.addOrUpdateActivity(app.packageManager, activityInfo)
            AndroidHostTestKit.addIntentFilterForActivity(
                app.packageManager,
                launcherComponent,
                IntentFilter(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_LAUNCHER)
                }
            )

            val notif = MediaNotification()
            val impl = notif.internalNativeImpl() as AndroidMediaNotificationImpl
            val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            try {
                notif.updateMetadata(MediaSessionMetadata(title = "Launchable Track"), durationSeconds = 60.0)
                notif.show(5101)

                val session = impl.currentMediaSession
                expect(session).toBeNotNull(); if (session == null) throw AssertionError("Expected MediaSession")
                expect(session.isActive).toBe(true)

                val sessionActivity = impl.latestSessionActivity
                expect(sessionActivity).toBeNotNull(); if (sessionActivity == null) throw AssertionError("Expected sessionActivity")
                val recordedLaunchIntent = AndroidHostTestKit.savedIntent(sessionActivity)
                expect(recordedLaunchIntent).toBeNotNull(); if (recordedLaunchIntent == null) throw AssertionError("Expected recordedLaunchIntent")
                expect(recordedLaunchIntent.component).toEqual(launcherComponent)
                expect((recordedLaunchIntent.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0).toBe(true)
                expect((recordedLaunchIntent.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP) != 0).toBe(true)
                expect((recordedLaunchIntent.flags and Intent.FLAG_ACTIVITY_CLEAR_TOP) != 0).toBe(true)

                val posted = AndroidHostTestKit.getNotification(nm, 5101)
                expect(posted?.contentIntent).toBeNotNull()
                val notifIntent = AndroidHostTestKit.savedIntent(posted!!.contentIntent)
                expect(notifIntent).toBeNotNull(); if (notifIntent == null) throw AssertionError("Expected notifIntent")
                expect(notifIntent.component).toEqual(launcherComponent)
            } finally {
                notif.dispose()
            }
        }

        it("falls back to hostContext and posts MediaStyle notification when attachToService startForeground throws") {
            val svcController = AndroidHostTestKit.buildService(TestMediaForegroundService::class.java)
            val service = svcController.create().get()
            AndroidHostTestKit.setServiceThrowInStartForeground(
                service,
                IllegalStateException("ForegroundServiceStartNotAllowedException")
            )
            AndroidViewHandle.activeContext = null

            val notif = MediaNotification()
            val impl = notif.internalNativeImpl() as AndroidMediaNotificationImpl
            val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            try {
                notif.updateMetadata(
                    MediaSessionMetadata(title = "Fallback Track", artist = "Fallback Artist"),
                    durationSeconds = 95.0
                )
                notif.updatePlaybackState(
                    isPlaying = true,
                    isBuffering = false,
                    positionSeconds = 5.0,
                    durationSeconds = 95.0
                )

                val attached = AndroidMediaNotificationHost.attachToService(
                    notification = notif,
                    service = service,
                    notificationId = 2001
                )
                expect(attached).toBe(false)
                expect(impl.isShowing).toBe(false)
                expect(impl.boundService).toBeNull()
                expect(notif.isShowing).toBe(false)

                notif.show(2002)

                expect(impl.isShowing).toBe(true)
                expect(impl.boundService).toBeNull()
                expect(notif.isShowing).toBe(true)
                expect(notif.activeNotificationId).toEqual(2002)

                val session = impl.currentMediaSession
                expect(session).toBeNotNull()
                if (session == null) throw AssertionError("Expected MediaSession to be created")
                expect(session.isActive).toBe(true)

                val posted = AndroidHostTestKit.getNotification(nm, 2002)
                expect(posted).toBeNotNull()
                if (posted == null) throw AssertionError("Expected NotificationManager.notify(2002, ...) to post notification")
                expect(posted.extras.getString(Notification.EXTRA_TEMPLATE)).toEqual(Notification.MediaStyle::class.java.name)
                @Suppress("DEPRECATION")
                val token = posted.extras.getParcelable<MediaSession.Token>(Notification.EXTRA_MEDIA_SESSION)
                expect(token).toEqual(session.sessionToken)
                expect(posted.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()).toEqual("Fallback Track")
            } finally {
                notif.dispose()
                svcController.destroy()
            }
        }
}
