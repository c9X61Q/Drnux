package dev.drnux

import android.content.res.Configuration
import android.content.Intent
import android.content.ActivityNotFoundException
import android.os.Bundle
import android.text.InputFilter
import android.view.*
import android.view.inputmethod.InputMethodManager
import android.widget.*
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.radiobutton.MaterialRadioButton
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.google.android.material.R as M
import kotlinx.coroutines.*
import java.io.File

class MainActivity : MaterialScreen() {
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val boxes by lazy { Containers(applicationContext) }
    private val terminals = mutableMapOf<File, Console>()

    private var homeVisible = false
    private var busy = false

    private companion object {
        const val EXPORT_BACKUP = 80
        const val IMPORT_BACKUP = 81
    }
    private var exportId: String? = null

    @Suppress("DEPRECATION")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request, result, data)
        val uri = data?.data?.takeIf { result == RESULT_OK && it.scheme == "content" }
        if (request == EXPORT_BACKUP) {
            val guest = boxes.list().firstOrNull { it.dir.name == exportId }
            exportId = null
            if (uri != null && guest != null && !busy) task("正在备份 ${guest.name}", completed = {
                message("备份完成", "容器已导出到所选文件。")
            }) { boxes.backup(guest, uri, it) }
        } else if (request == IMPORT_BACKUP && uri != null && !busy) {
            var restored: Guest? = null
            task("正在恢复容器", completed = {
                restored?.let { message("恢复完成", "已创建「${it.name}」，运行方式为 PRoot。") }
            }) { restored = boxes.restore(uri, it) }
        }
    }

    @Suppress("DEPRECATION")
    private fun pickBackup(request: Int, filename: String? = null) {
        val exporting = filename != null
        val intent = Intent(if (exporting) Intent.ACTION_CREATE_DOCUMENT else Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(if (exporting) "application/gzip" else "*/*")
        if (filename != null) intent.putExtra(Intent.EXTRA_TITLE, filename)
        try { startActivityForResult(intent, request) }
        catch (_: ActivityNotFoundException) {
            exportId = null
            message("无法选择文件", "系统没有可用的文件选择器。")
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        exportId = state?.getString("exportGuest")
        home()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("exportGuest", exportId)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        if (homeVisible) home()
    }

    override fun onConfigurationChanged(config: Configuration) {
        super.onConfigurationChanged(config)
        if (homeVisible) home()
    }

    private fun show(view: View, home: Boolean = false) {
        homeVisible = home
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(frame.windowToken,0)
        frame.removeAllViews()
        frame.addView(view,fill,fill)
    }


    private fun home() {
        val guests = boxes.list()
        val compactHeight = resources.configuration.screenHeightDp < 700
        val page = column().apply {
            addView(row().apply {
                setPadding(dp(20),dp(8),dp(8),dp(8))
                addView(ImageView(context).apply { setImageResource(R.drawable.mark) },dp(34),dp(34))
                gap(12)
                flex(titleLine("Drnux"))
                if (compactHeight && guests.isNotEmpty()) addView(action("新建",R.drawable.ic_plus) { create() })
                addView(icon("容器工具", R.drawable.ic_more) { containerTools() })
                addView(icon("使用帮助",R.drawable.ic_info) {
                    message("使用 Drnux","新建容器后，可打开终端或已配置的桌面。默认 PRoot 无需 Root。\n\n轻点桌面左侧的把手，展开键盘、应用、等比缩放和触控模式工具条。点外侧收起。\n\n桌面在独立的 Android 窗口中运行。可在最近任务中切换，返回键将窗口放入后台。最多保留四个图形窗口，包含触控测试。")
                })
            })
        }
        if (guests.isEmpty()) {
            page.addView(welcome(),LinearLayout.LayoutParams(fill,0,1f))
            show(page,true)
            return
        }
        val list = column().apply {
            pad(if (wide) 24 else 16,12)
            addView(row().apply {
                pad(4,0)
                flex(heading("我的容器"))
                addView(label("${guests.size} 个环境",tone=dim))
            })
            gap(18)
            guests.chunked(if (wide) 2 else 1).forEach { group ->
                addView(row().apply {
                    gravity = Gravity.TOP
                    flex(guestCard(group.first()))
                    if (wide) {
                        gap(16)
                        flex(group.getOrNull(1)?.let { guestCard(it) } ?: Space(context))
                    }
                })
                gap(16)
            }
            if (!compactHeight) gap(90)
        }
        page.addView(ScrollView(this).apply { addView(list,fill,wrap) },LinearLayout.LayoutParams(fill,0,1f))
        show(FrameLayout(this).apply {
            addView(page,fill,fill)
            if (!compactHeight) addView(ExtendedFloatingActionButton(context).apply {
                text = "新建容器"
                setIconResource(R.drawable.ic_plus)
                setOnClickListener { create() }
            },FrameLayout.LayoutParams(wrap,wrap,Gravity.BOTTOM or Gravity.END).apply {
                marginEnd = dp(20)
                bottomMargin = dp(20)
            })
        },true)
    }

    private fun welcome() = ScrollView(this).apply {
        isFillViewport = true
        val art = ImageView(context).apply {
            setImageResource(R.drawable.welcome)
            adjustViewBounds = true
        }
        val copy = column().apply {
            gravity = Gravity.CENTER
            addView(heading("创建第一个容器").apply { gravity = Gravity.CENTER })
            gap(12)
            addView(label("可选 5 个 Linux 发行版和多种桌面\n内置 Alpine 和 Weston，可离线部署",
                M.style.TextAppearance_Material3_BodyLarge,dim).apply { gravity = Gravity.CENTER })
            gap(26)
            addView(action("新建容器",R.drawable.ic_plus) { create() }.apply { pad(26,10) },wrap,wrap)
        }
        val horizontal = wide || resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER
            orientation = if (horizontal) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            pad(20,24)
            if (horizontal) {
                flex(art,dp(188))
                gap(14)
                flex(copy)
            } else {
                addView(art,fill,dp(204))
                gap(26)
                addView(copy)
                gap(60)
            }
        },fill,wrap)
    }

    private fun guestCard(g: Guest) = card().apply {
        val active = terminals.containsKey(g.dir)
        val pending = g.pending.exists()
        val graphical = g.session != Session.SHELL
        val running = DesktopTasks.find(context,g) != null
        addView(column().apply {
            pad(16,12)
            addView(row().apply {
                addView(badge(R.drawable.ic_mountain))
                gap(12)
                flex(column().apply {
                    addView(titleLine(g.name))
                    gap(2)
                    addView(label("${g.distro.label}  ·  ${g.session.label}  ·  ${g.engine.label}",tone=dim))
                })
                addView(icon("管理 ${g.name}",R.drawable.ic_more) { manage(g) })
            })
            gap(18)
            addView(row().apply {
                flex(action(if (active) "返回终端" else "终端",R.drawable.ic_terminal,
                    R.attr.tonalButtonStyle) { terminal(g) })
                if (graphical) {
                    gap(10)
                    val title = if (pending) "继续安装" else if (running) "返回桌面" else "打开桌面"
                    flex(action(title,R.drawable.ic_desktop) {
                        if (pending) task("正在配置 ${g.name}") { boxes.install(g,it) }
                        else DesktopTasks.open(this@MainActivity,g,false)
                    })
                }
            })
            gap(4)
            addView(row().apply {
                val state = when {
                    pending -> "桌面待安装"
                    active && running -> "终端和桌面已打开"
                    active -> "终端运行中"
                    running -> "桌面窗口已打开"
                    else -> "未启动"
                }
                flex(label(state,M.style.TextAppearance_Material3_LabelMedium,
                    if (active || running) green else dim).apply { pad(6,0) })
                if (graphical && !pending) addView(action("触控测试",R.drawable.ic_touch,M.attr.borderlessButtonStyle) { DesktopTasks.open(this@MainActivity,g,true) })
            })
        },fill,wrap)
    }

    private fun create() {
        var os = Distro.ALPINE
        var session = Session.WESTON
        val used = boxes.list().map { it.name }
        fun defaultName() = generateSequence(1) { it+1 }.map { "${os.label} $it" }.first { it !in used }
        val input = TextInputEditText(this).apply {
            background = null
            pad(16,14)
            setSingleLine()
            filters = arrayOf(InputFilter.LengthFilter(32))
            setText(defaultName())
            selectAll()
        }
        val field = TextInputLayout(this,null,M.attr.textInputOutlinedStyle).apply {
            hint = "容器名称"
            addView(input,fill,wrap)
        }
        val normal = MaterialRadioButton(this).apply { id = View.generateViewId(); text = "PRoot（无需 Root）" }
        val root = MaterialRadioButton(this).apply { id = View.generateViewId(); text = "chroot（需要 su 授权）" }
        val note = label("",tone=dim)
        fun selector() = action("",R.drawable.ic_expand,R.attr.tonalButtonStyle) {}.apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            iconGravity = com.google.android.material.button.MaterialButton.ICON_GRAVITY_END
        }
        val system = selector()
        val desktop = selector()
        fun refresh() {
            system.text = os.title
            desktop.text = session.label
            note.text = buildString {
                if (os == Distro.ALPINE && session in listOf(Session.WESTON,Session.SHELL))
                    append("离线部署，约占 360 MB。")
                else if (session == Session.SHELL) append("联网下载 ARM64 基础系统。")
                else append("联网安装，建议预留 2–6 GB。请保持应用运行。")
                if (session == Session.XFCE) append(" Xfce 通过 XWayland 运行。")
                if (session in listOf(Session.KDE,Session.GNOME,Session.MOBILE))
                    append(" 实验性嵌套桌面，部分设备可能无法启动。")
                if (session == Session.MOBILE) append(" 使用 postmarketOS 移动版 Shell。")
                if (os == Distro.FEDORA44) append(" Fedora 在新版 Android 上兼容性待验证。")
            }
        }
        system.setOnClickListener {
            val options = Distro.entries
            MaterialAlertDialogBuilder(this).setTitle("发行版")
                .setSingleChoiceItems(options.map { it.title + if (it == os) "  ✓" else "" }.toTypedArray(),options.indexOf(os)) { d,i ->
                    val rename = input.text.toString() == defaultName()
                    os = options[i]
                    if (rename) input.setText(defaultName())
                    if (!os.supports(session)) session = Session.GNOME
                    refresh()
                    d.dismiss()
                }.show()
        }
        desktop.setOnClickListener {
            val options = Session.entries.filter(os::supports)
            MaterialAlertDialogBuilder(this).setTitle("桌面环境")
                .setSingleChoiceItems(options.map { it.label + if (it == session) "  ✓" else "" }.toTypedArray(),options.indexOf(session)) { d,i ->
                    session = options[i]
                    refresh()
                    d.dismiss()
                }.show()
        }
        refresh()
        val form = column().apply {
            pad(24,8)
            addView(field)
            gap(14)
            addView(label("发行版",M.style.TextAppearance_Material3_LabelLarge,green))
            addView(system,fill,wrap)
            gap(6)
            addView(label("桌面环境",M.style.TextAppearance_Material3_LabelLarge,green))
            addView(desktop,fill,wrap)
            gap(12)
            addView(label("运行方式",M.style.TextAppearance_Material3_LabelLarge,green))
            addView(RadioGroup(context).apply {
                addView(normal,fill,dp(48))
                addView(root,fill,dp(48))
                check(normal.id)
            })
            gap(8)
            addView(note)
        }
        val dialog = MaterialAlertDialogBuilder(this).setTitle("新建容器")
            .setIcon(R.drawable.ic_box).setView(ScrollView(this).apply { addView(form) })
            .setPositiveButton("部署",null).setNegativeButton("取消",null).show()
        dialog.getButton(-1).setOnClickListener {
            val name = input.text.toString().trim()
            if (name.isBlank() || boxes.list().any { it.name == name }) {
                field.error = "请输入未使用的名称"
            } else {
                val engine = if (root.isChecked) Engine.CHROOT else Engine.PROOT
                dialog.dismiss()
                task("正在部署 $name") { update -> boxes.create(name,engine,os,session,update) }
            }
        }
    }

    private fun task(title: String, deleting: Boolean = false, completed: () -> Unit = {},
                     work: suspend ((Int, String) -> Unit) -> Unit) {
        busy = true
        val bar = LinearProgressIndicator(this).apply { isIndeterminate = deleting }
        val detail = label("",tone=dim)
        show(column().apply {
            pad(30)
            gravity = Gravity.CENTER_VERTICAL
            panel { heading(title) }
            gap(14)
            addView(bar,fill,wrap)
            gap(12)
            addView(detail)
        })
        io.launch {
            val result = runCatching {
                work { value, stage -> runOnUiThread {
                    bar.isIndeterminate = value < 0
                    if (value >= 0) bar.progress = value
                    detail.text = if (value < 0) stage else "$stage  $value%"
                } }
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                busy = false
                home()
                result.fold(onSuccess = { completed() }, onFailure = {
                    if (it !is CancellationException) message("操作失败", it.message ?: it.toString())
                })
            }
        }
    }

    private fun containerTools() {
        MaterialAlertDialogBuilder(this).setTitle("容器工具").setItems(arrayOf("从备份恢复")) { _, _ ->
            MaterialAlertDialogBuilder(this).setTitle("恢复容器备份")
                .setMessage("请选择可信的 Drnux 备份。恢复会创建新的 PRoot 容器，原容器保持不变。")
                .setNegativeButton("取消", null)
                .setPositiveButton("选择文件") { _, _ -> pickBackup(IMPORT_BACKUP) }.show()
        }.setNegativeButton("关闭", null).show()
    }

    private fun manage(g: Guest) {
        val active = terminals[g.dir]
        val desktop = DesktopTasks.find(this, g)
        val test = DesktopTasks.find(this, g, true)
        val options = mutableListOf<Pair<String, () -> Unit>>()
        fun option(label: String, action: () -> Unit) { options.add(label to action) }
        option("启动诊断") {
            var report = ""
            task("正在检查 ${g.name}", completed = { message("启动诊断", report) }) { progress ->
                progress(-1, "正在检查客体架构、加载器和 PRoot 启动")
                report = boxes.diagnose(g)
            }
        }
        if (active != null) option("结束终端") { active.stop() }
        for ((kind, window) in listOf("桌面" to desktop, "触控测试" to test)) {
            if (window == null) continue
            option("结束$kind") {
                MaterialAlertDialogBuilder(this).setTitle("结束「${g.name}」的$kind？")
                    .setMessage("窗口中未保存的内容会丢失。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("结束") { _, _ ->
                        window.finishAndRemoveTask()
                        frame.postDelayed({ if (homeVisible && !busy) home() }, 250)
                    }.show()
            }
        }
        option("导出备份") {
            if (active != null || desktop != null || test != null) {
                message("容器正在使用", "请先结束此容器的终端、桌面和触控测试，再导出备份。")
            } else {
                val filename = g.name.replace('/', '_').replace('\\', '_')
                exportId = g.dir.name
                pickBackup(EXPORT_BACKUP, "Drnux-$filename.tar.gz")
            }
        }
        if (active == null && desktop == null && test == null) option("删除容器") {
            MaterialAlertDialogBuilder(this).setTitle("删除「${g.name}」？")
                .setMessage("这个容器内的所有文件都会被永久删除。")
                .setPositiveButton("删除") { _, _ -> task("正在删除", deleting = true) { boxes.remove(g) } }
                .setNegativeButton("取消", null).show()
        }
        MaterialAlertDialogBuilder(this).setTitle(g.name)
            .setItems(options.map { it.first }.toTypedArray()) { _, index -> options[index].second() }
            .setNegativeButton("关闭", null).show()
    }
    private fun message(title: String, text: String) {
        MaterialAlertDialogBuilder(this).setTitle(title).setMessage(text).setPositiveButton("知道了",null).show()
    }
    private fun toolbar(title: String) = row().apply {
        pad(4,6)
        addView(icon("返回",R.drawable.ic_back) { home() })
        gap(4)
        flex(titleLine(title))
    }
    private fun terminal(g: Guest) {
        val console = terminals[g.dir] ?: run {
            val access = try { GuestAccess.acquire(g, shared = true) } catch (e: Exception) {
                message("无法打开终端", e.message ?: e.toString())
                return
            }
            try {
                Console(this, boxes.command(g, "desktop", "/bin/sh", "-l")) {
                    access.close()
                    terminals.remove(g.dir)
                    if (homeVisible && !busy && !isDestroyed) home()
                }.also { terminals[g.dir] = it }
            } catch (e: Exception) {
                access.close()
                message("无法打开终端", e.message ?: e.toString())
                return
            }
        }
        val view = console.view
        (view.parent as? ViewGroup)?.removeView(view)
        show(column().apply {
            panel { toolbar(g.name).apply {
                addView(action("结束",R.drawable.ic_stop,M.attr.borderlessButtonStyle) { console.stop() })
            } }
            addView(view,LinearLayout.LayoutParams(fill,0,1f))
            val keys = listOf("Esc" to "\u001b","Tab" to "\t","Ctrl C" to "\u0003","↑" to "\u001b[A","↓" to "\u001b[B","←" to "\u001b[D","→" to "\u001b[C")
            panel { row().apply {
                keys.forEach { (key,seq) ->
                    flex(action(key,style=M.attr.borderlessButtonStyle) { console.session.write(seq) }.apply { pad(0,4); textSize=12f })
                }
            } }
        })
        view.requestFocus()
    }
    override fun onBackPressed() {
        if (busy) return
        if (homeVisible) moveTaskToBack(true) else home()
    }
    override fun onDestroy() {
        terminals.values.toList().forEach { it.stop() }
        io.cancel()
        super.onDestroy()
    }
}
