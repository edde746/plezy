package com.edde746.plezy.downloads.android

import android.Manifest
import android.app.NotificationManager
import com.edde746.plezy.downloads.BaseDirectory
import com.edde746.plezy.downloads.DownloadTask
import com.edde746.plezy.downloads.TaskNotification
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import kotlin.test.assertEquals

/** What a download worker without a foreground service leaves in the notifications once it ends. */
@RunWith(RobolectricTestRunner::class)
class DownloadNotificationsTest {
    private val context = RuntimeEnvironment.getApplication().also { shadowOf(it).grantPermissions(Manifest.permission.POST_NOTIFICATIONS) }
    private val shown = shadowOf(context.getSystemService(NotificationManager::class.java))
    private val notifications = DownloadNotifications(context).apply { ensureChannel() }

    private fun task(state: TaskNotification.State) = TaskNotification(
        DownloadTask(taskId = "t1", url = "https://s/f", filename = "f", directory = "d", baseDirectory = BaseDirectory.APPLICATION_DOCUMENTS, metaData = "", displayName = "Film", creationTime = 1),
        state,
        title = "Film",
        body = "97 %",
        progress = 0.97,
    )

    @Test
    fun `the running notification goes with the worker and a finished one stays`() {
        notifications.show(task(TaskNotification.State.RUNNING))
        notifications.show(task(TaskNotification.State.COMPLETE))
        assertEquals(2, shown.size())

        notifications.workerEnded()

        assertEquals(1, shown.size())
        assertEquals("t1", shown.activeNotifications.single().tag)
    }
}
