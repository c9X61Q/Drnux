package dev.drnux

import android.app.Activity
import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

/** wlroots has one native compositor per process. Each occupied slot owns one task. */
object DesktopTasks {
    private val slots = listOf(DesktopActivity::class.java, DesktopB::class.java,
        DesktopC::class.java, DesktopD::class.java)

    private fun uri(g: Guest, test: Boolean) =
        Uri.Builder().scheme("drnux").authority(if (test) "touch" else "desktop")
            .appendPath(g.dir.name).build()

    private fun tasks(context: Context) =
        context.getSystemService(ActivityManager::class.java).appTasks.mapNotNull { task ->
            runCatching { task.taskInfo.baseIntent to task }.getOrNull()
        }

    fun find(context: Context, g: Guest, test: Boolean = false) =
        tasks(context).firstOrNull { it.first.data == uri(g,test) }?.second

    fun intent(context: Context, g: Guest, test: Boolean): Intent? {
        val used = tasks(context).map { it.first.component }
        val slot = slots.firstOrNull { ComponentName(context,it) !in used } ?: return null
        return Intent(context,slot).setData(uri(g,test)).addFlags(
            Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun open(activity: Activity, g: Guest, test: Boolean) {
        val existing = find(activity,g,test)
        if (existing != null && runCatching { existing.moveToFront() }.isSuccess) return
        val target = intent(activity,g,test)
        if (target != null) activity.startActivity(target)
        else Toast.makeText(activity,"已有四个图形窗口，请先关闭一个",Toast.LENGTH_LONG).show()
    }
}

class DesktopB : DesktopActivity()
class DesktopC : DesktopActivity()
class DesktopD : DesktopActivity()
