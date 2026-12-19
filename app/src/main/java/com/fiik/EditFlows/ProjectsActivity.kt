package com.fiik.EditFlows

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.text.format.DateUtils
import android.widget.EditText
import android.widget.PopupMenu
import androidx.appcompat.widget.Toolbar
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.fiik.EditFlows.databinding.ActivityProjectsBinding
import com.fiik.EditFlows.databinding.ItemProjectBinding
import com.fiik.EditFlows.io.ProjectStore
import com.fiik.EditFlows.io.ProjectSummary
import com.fiik.EditFlows.timeline.TimeFormat
import com.google.android.material.floatingactionbutton.FloatingActionButton

/**
 * Tela de projetos: lista com thumbnail, criar/renomear/excluir/abrir.
 * Não fica no MainActivity para não misturar lista e editor.
 */
class ProjectsActivity : androidx.appcompat.app.AppCompatActivity() {
    private lateinit var store: ProjectStore
    private lateinit var adapter: ProjectAdapter
    private lateinit var binding: ActivityProjectsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityProjectsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        store = ProjectStore(this)
        adapter = ProjectAdapter(store) { id -> openEditor(id) }
        binding.projectList.layoutManager = LinearLayoutManager(this)
        binding.projectList.adapter = adapter
        binding.newProjectButton.setOnClickListener { showNewProjectDialog() }

        setSupportActionBar(binding.projectsToolbar)
        title = getString(R.string.app_name)
    }

    override fun onResume() {
        super.onResume()
        adapter.submitList(store.list())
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
    }

    override fun getItemCount(): Int = projects.size
}

