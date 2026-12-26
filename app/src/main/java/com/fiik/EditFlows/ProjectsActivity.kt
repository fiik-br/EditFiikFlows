package com.fiik.EditFlows

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.text.format.DateUtils
import android.util.Log
import android.util.TypedValue
import android.view.Menu
import android.view.MenuItem
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.Toolbar
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.fiik.EditFlows.about.AboutInfo
import com.fiik.EditFlows.databinding.ActivityProjectsBinding
import com.fiik.EditFlows.databinding.ItemProjectBinding
import com.fiik.EditFlows.io.ProjectStore
import com.fiik.EditFlows.io.ProjectSummary
import com.fiik.EditFlows.legal.LegalDocuments
import com.fiik.EditFlows.legal.TermsAcceptance
import com.fiik.EditFlows.timeline.TimeFormat
import com.fiik.EditFlows.update.ApkDownloadResult
import com.fiik.EditFlows.update.AppUpdater
import com.fiik.EditFlows.update.ReleaseNotesRenderer
import com.fiik.EditFlows.update.UpdateAction
import com.fiik.EditFlows.update.UpdateChecker
import com.fiik.EditFlows.update.UpdateFlow
import com.fiik.EditFlows.update.UpdateInfo
import com.fiik.EditFlows.update.UpdateSeenStore
import com.google.android.material.floatingactionbutton.FloatingActionButton
import java.io.File

/**
 * Tela de projetos: lista com thumbnail, criar/renomear/excluir/abrir.
 * Não fica no MainActivity para não misturar lista e editor.
 */
class ProjectsActivity : androidx.appcompat.app.AppCompatActivity() {
    private lateinit var store: ProjectStore
    private lateinit var adapter: ProjectAdapter
    private lateinit var binding: ActivityProjectsBinding

    private val createBackup = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) exportBackupTo(uri)
    }

    private val openBackup = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) restoreBackupFrom(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityProjectsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        store = ProjectStore(this)
        adapter = ProjectAdapter(store) { id -> openEditor(id) }
        binding.projectList.layoutManager = if (
            resources.configuration.smallestScreenWidthDp >= 600
        ) {
            GridLayoutManager(this, 2)
        } else {
            LinearLayoutManager(this)
        }
        binding.projectList.adapter = adapter
        binding.newProjectButton.setOnClickListener { showNewProjectDialog() }

        setSupportActionBar(binding.projectsToolbar)
        title = getString(R.string.app_name)

        if (TermsAcceptance.isAccepted(this)) {
            runAutoUpdateCheckOnce()
        } else {
            showFirstRunTermsDialog()
        }
    }

    override fun onResume() {
        super.onResume()
        adapter.submitList(store.list())
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.projects_menu, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.findItem(R.id.action_dont_disturb)?.isChecked =
            UpdateSeenStore.isDontDisturb(this)
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_check_update -> {
                checkForUpdate(manual = true)
                true
            }
            R.id.action_dont_disturb -> {
                val enabled = !UpdateSeenStore.isDontDisturb(this)
                UpdateSeenStore.setDontDisturb(this, enabled)
                item.isChecked = enabled
                toast(
                    if (enabled) R.string.update_dont_disturb_enabled
                    else R.string.update_dont_disturb_disabled
                )
                true
            }
            R.id.action_backup_projects -> {
                if (store.list().isEmpty()) {
                    toast(R.string.backup_empty)
                } else {
                    createBackup.launch(getString(R.string.backup_file_name))
                }
                true
            }
            R.id.action_restore_projects -> {
                openBackup.launch(arrayOf("*/*"))
                true
            }
            R.id.action_terms -> {
                showLegalDocumentsDialog()
                true
            }
            R.id.action_about -> {
                showAboutDialog()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun exportBackupTo(uri: Uri) {
        Thread {
            val result = runCatching {
                val out = contentResolver.openOutputStream(uri)
                    ?: error("Sem acesso ao destino do backup")
                out.use { stream -> store.exportBackup(stream) }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.fold(
                    onSuccess = { count ->
                        toast(
                            if (count > 0) getString(R.string.backup_success, count)
                            else getString(R.string.backup_empty)
                        )
                    },
                    onFailure = { error ->
                        Log.e("Text3DEditor", "Falha ao criar backup", error)
                        toast(R.string.backup_error)
                    }
                )
            }
        }.start()
    }

    private fun restoreBackupFrom(uri: Uri) {
        Thread {
            val result = runCatching {
                val input = contentResolver.openInputStream(uri)
                    ?: error("Sem acesso ao arquivo de backup")
                input.use { stream -> store.restoreBackup(stream) }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.fold(
                    onSuccess = { count ->
                        if (count > 0) {
                            adapter.submitList(store.list())
                            toast(getString(R.string.restore_success, count))
                        } else {
                            toast(R.string.restore_empty)
                        }
                    },
                    onFailure = { error ->
                        Log.e("Text3DEditor", "Falha ao restaurar backup", error)
                        toast(R.string.restore_error)
                    }
                )
            }
        }.start()
    }

    private fun runAutoUpdateCheckOnce() {
        if (autoUpdateChecked) return
        autoUpdateChecked = true
        checkForUpdate(manual = false)
    }

    private fun showFirstRunTermsDialog() {
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.terms_title)
            .setView(buildLegalScrollView())
            .setCancelable(false)
            .setNegativeButton(R.string.terms_decline) { _, _ ->
                toast(R.string.terms_declined)
                finishAffinity()
            }
            .setPositiveButton(R.string.terms_accept) { _, _ ->
                TermsAcceptance.accept(this)
                runAutoUpdateCheckOnce()
            }
            .create()
        dialog.setCanceledOnTouchOutside(false)
        dialog.show()
    }

    private fun showLegalDocumentsDialog() {
        AlertDialog.Builder(this)
            .setTitle(R.string.terms_title)
            .setView(buildLegalScrollView())
            .setPositiveButton(R.string.terms_close, null)
            .show()
    }

    private fun buildLegalScrollView(): ScrollView =
        buildTextScrollView(LegalDocuments.combined(this))

    private fun buildTextScrollView(markdown: String): ScrollView {
        val pad = (24 * resources.displayMetrics.density).toInt()
        val maxHeight = (resources.displayMetrics.heightPixels * 0.5f).toInt().coerceAtLeast(1)
        val text = TextView(this).apply {
            text = ReleaseNotesRenderer.render(this@ProjectsActivity, markdown)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setLineSpacing(0f, 1.15f)
            setPadding(pad, pad / 2, pad, pad / 2)
        }
        return ScrollView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                maxHeight
            )
            addView(text)
        }
    }

    private fun checkForUpdate(manual: Boolean) {
        val localVersion = BuildConfig.VERSION_NAME
        Thread {
            val info = UpdateChecker.fetchLatest()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (manual) {
                    handleManualUpdateResult(info, localVersion)
                } else {
                    handleAutoUpdateResult(info, localVersion)
                }
            }
        }.start()
    }

    private fun handleAutoUpdateResult(info: UpdateInfo?, localVersion: String) {
        val action = UpdateFlow.resolve(
            info = info,
            localVersion = localVersion,
            lastSeenVersion = UpdateSeenStore.lastSeenVersion(this),
            updatedInstall = UpdateFlow.wasUpdatedInstall(this),
            dontDisturb = UpdateSeenStore.isDontDisturb(this)
        )
        when (action) {
            is UpdateAction.OfferUpdate -> showUpdateDialog(action.info, localVersion)
            is UpdateAction.ShowWhatsNew -> {
                UpdateSeenStore.markSeen(this, localVersion)
                showWhatsNewDialog(action.info)
            }
            UpdateAction.MarkSeen -> UpdateSeenStore.markSeen(this, localVersion)
            UpdateAction.None -> Unit
        }
    }

    private fun handleManualUpdateResult(info: UpdateInfo?, localVersion: String) {
        when {
            info == null -> toast(R.string.update_check_failed)
            UpdateChecker.isNewer(info.versionName, localVersion) -> {
                showUpdateDialog(info, localVersion)
            }
            else -> toast(getString(R.string.update_up_to_date, localVersion))
        }
    }

    private fun showWhatsNewDialog(info: UpdateInfo) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.whats_new_title, info.versionName))
            .setView(buildTextScrollView(info.notes))
            .setPositiveButton(R.string.whats_new_ok, null)
            .show()
    }

    private fun showAboutDialog() {
        val density = resources.displayMetrics.density
        val pad = (24 * density).toInt()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, pad / 2)
        }
        fun addText(
            text: CharSequence,
            sizeSp: Float,
            colorRes: Int,
            topPad: Int,
            bold: Boolean = false
        ) {
            content.addView(TextView(this).apply {
                this.text = text
                setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
                setTextColor(ContextCompat.getColor(this@ProjectsActivity, colorRes))
                setPadding(0, topPad, 0, 0)
                if (bold) setTypeface(typeface, Typeface.BOLD)
            })
        }
        fun addLink(labelRes: Int, url: String) {
            content.addView(TextView(this).apply {
                text = getString(labelRes)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setTextColor(ContextCompat.getColor(this@ProjectsActivity, R.color.primary))
                paintFlags = paintFlags or Paint.UNDERLINE_TEXT_FLAG
                setPadding(0, (pad * 2 / 3), 0, 0)
                setOnClickListener { openExternalLink(url) }
            })
        }
        addText(getString(R.string.app_name), 20f, R.color.text_primary, 0, bold = true)
        addText(
            getString(
                R.string.about_version,
                AboutInfo.versionLabel(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
            ),
            14f,
            R.color.text_secondary,
            pad / 4
        )
        addText(getString(R.string.about_description), 14f, R.color.text_primary, pad / 2)
        addText(getString(R.string.about_license_note), 13f, R.color.text_secondary, pad / 2)
        addLink(R.string.about_repository, AboutInfo.REPOSITORY_URL)
        addLink(R.string.about_issues, AboutInfo.ISSUES_URL)
        addLink(R.string.about_license, AboutInfo.LICENSE_URL)
        AlertDialog.Builder(this)
            .setTitle(R.string.about_dialog_title)
            .setView(ScrollView(this).apply { addView(content) })
            .setPositiveButton(R.string.terms_close, null)
            .show()
    }

    private fun openExternalLink(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (error: Exception) {
            toast(R.string.about_open_error)
        }
    }

    private fun showUpdateDialog(info: UpdateInfo, localVersion: String) {
        val canDownload = info.apkUrl != null
        val message = if (canDownload) {
            getString(R.string.update_available_message, info.versionName, localVersion)
        } else {
            getString(R.string.update_no_apk, info.versionName)
        }
        val builder = AlertDialog.Builder(this)
            .setTitle(getString(R.string.update_available_title) + " · " + info.versionName)
            .setNegativeButton(R.string.update_later, null)
            .setNeutralButton(R.string.update_dont_disturb) { _, _ ->
                UpdateSeenStore.setDontDisturb(this, true)
                toast(R.string.update_dont_disturb_enabled)
            }
        val pad = (24 * resources.displayMetrics.density).toInt()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
        }
        content.addView(TextView(this).apply {
            text = message
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        })
        if (info.notes.isNotBlank()) {
            content.addView(TextView(this).apply {
                text = ReleaseNotesRenderer.render(this@ProjectsActivity, info.notes)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setLineSpacing(0f, 1.15f)
                setPadding(0, pad, 0, 0)
            })
        }
        val scroll = ScrollView(this).apply { addView(content) }
        builder.setView(scroll)
        if (canDownload) {
            builder.setPositiveButton(R.string.update_download) { _, _ -> startDownload(info) }
        }
        builder.show()
    }

    private fun startDownload(info: UpdateInfo) {
        val apkUrl = info.apkUrl ?: return
        if (!AppUpdater.canRequestInstall(this)) {
            AlertDialog.Builder(this)
                .setMessage(R.string.update_install_permission)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.update_download) { _, _ ->
                    AppUpdater.openInstallPermissionSettings(this)
                }
                .show()
            return
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (24 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
            addView(ProgressBar(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            })
            addView(TextView(context).apply {
                text = getString(R.string.update_downloading)
                setPadding(0, pad / 2, 0, 0)
            })
        }
        val dialog = AlertDialog.Builder(this)
            .setView(container)
            .setCancelable(false)
            .create()
        dialog.show()

        Thread {
            val dest = File(cacheDir, "updates/EditFlows-${info.versionName}.apk")
            val result = AppUpdater.downloadVerified(apkUrl, dest, info.apkSha256)
            runOnUiThread {
                dialog.dismiss()
                if (isFinishing || isDestroyed) return@runOnUiThread
                when (result) {
                    ApkDownloadResult.Success -> AppUpdater.installApk(this, dest)
                    ApkDownloadResult.ChecksumMismatch ->
                        toast(R.string.update_checksum_failed)
                    ApkDownloadResult.MissingChecksum ->
                        toast(R.string.update_checksum_missing)
                    ApkDownloadResult.Failed -> toast(R.string.update_download_failed)
                }
            }
        }.start()
    }

    private fun toast(message: Int) = toast(getString(message))

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    companion object {
        private var autoUpdateChecked = false
    }

    private fun showNewProjectDialog() {
        val nameInput = EditText(this).apply {
            setHint(R.string.project_name_hint)
            setSingleLine()
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.new_project)
            .setView(nameInput)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.create) { _, _ ->
                val name = nameInput.text.toString()
                if (name.isBlank()) {
                    android.widget.Toast.makeText(this, R.string.project_name_required, android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    openEditor(store.create(name).id)
                }
            }
            .show()
    }

    internal fun confirmDelete(id: String) {
        AlertDialog.Builder(this)
            .setTitle(R.string.delete_project)
            .setMessage(R.string.delete_project_confirm)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ ->
                store.delete(id)
                adapter.submitList(store.list())
            }
            .show()
    }

    private fun openEditor(id: String) {
        val intent = Intent(this, MainActivity::class.java)
        intent.putExtra(MainActivity.EXTRA_PROJECT_ID, id)
        startActivity(intent)
    }
}

class ProjectAdapter(
    private val store: ProjectStore,
    private val onOpen: (String) -> Unit
) : RecyclerView.Adapter<ProjectAdapter.ViewHolder>() {
    private var projects = listOf<ProjectSummary>()

    fun submitList(list: List<ProjectSummary>) {
        projects = list
        notifyDataSetChanged()
    }

    inner class ViewHolder(val binding: ItemProjectBinding) :
        RecyclerView.ViewHolder(binding.root) {
        init {
            binding.root.setOnClickListener {
                projects.getOrNull(bindingAdapterPosition.takeIf { it >= 0 } ?: return@setOnClickListener)
                    ?.let { onOpen(it.id) }
            }
            binding.projectMenuButton.setOnClickListener { showMenu(it) }
        }

        private fun showMenu(anchor: android.view.View) {
            val project = projects.getOrNull(bindingAdapterPosition) ?: return
            PopupMenu(itemView.context, anchor).apply {
                menuInflater.inflate(R.menu.project_actions, menu)
                setOnMenuItemClickListener { item ->
                    when (item.itemId) {
                        R.id.actionRenameProject -> showRename(project)
                        R.id.actionDuplicateProject -> duplicate(project.id)
                        R.id.actionDeleteProject ->
                            (itemView.context as? ProjectsActivity)?.confirmDelete(project.id)
                    }
                    true
                }
                show()
            }
        }

        private fun showRename(project: ProjectSummary) {
            val input = EditText(itemView.context).apply {
                setText(project.name)
                setSingleLine()
            }
            AlertDialog.Builder(itemView.context)
                .setTitle(R.string.rename_project)
                .setView(input)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.save) { _, _ ->
                    val name = input.text.toString().trim()
                    if (name.isNotEmpty()) {
                        store.rename(project.id, name)
                        submitList(store.list())
                    }
                }
                .show()
        }

        private fun duplicate(id: String) {
            store.duplicate(id)
            submitList(store.list())
        }
    }

    override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemProjectBinding.inflate(
            android.view.LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val project = projects[position]
        holder.binding.projectName.text = project.name
        holder.binding.projectUpdated.text = DateUtils.getRelativeTimeSpanString(
            project.updatedAt.coerceAtLeast(1L),
            System.currentTimeMillis(),
            0L
        )
        holder.binding.projectDuration.text = TimeFormat.clock(project.durationMs)
        val thumbnail = store.thumbnailFile(project)?.let(::decodeThumbnail)
        if (thumbnail != null) {
            holder.binding.projectThumbnail.setImageBitmap(thumbnail)
        } else {
            holder.binding.projectThumbnail.setImageResource(R.drawable.ic_add)
        }
    }

    private fun decodeThumbnail(file: File): android.graphics.Bitmap? {
        val options = android.graphics.BitmapFactory.Options().apply { inSampleSize = 2 }
        return android.graphics.BitmapFactory.decodeFile(file.absolutePath, options)
    }

    override fun getItemCount(): Int = projects.size
}

