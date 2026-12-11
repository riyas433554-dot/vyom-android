package com.hermes.assistant

import android.app.Activity
import android.app.AlertDialog
import android.text.InputType
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File

/** Owner-confirmed, immutable binding of Factory test tasks to the Autopolis repository. */
internal class VyomFactoryAutopolisBindingDialog(
    private val activity: Activity,
    private val onStatus: (String) -> Unit
) {
    fun show() {
        val registry = VyomFactorySystemRegistry(File(activity.filesDir, "factory-system-registry"))
        val existing = try {
            registry.get(VyomFactoryAutopolisBindingPolicy.SYSTEM_ID)
        } catch (error: Exception) {
            onStatus("Autopolis binding registry is unreadable · ${error.javaClass.simpleName}")
            AlertDialog.Builder(activity).setTitle("AUTOPOLIS BINDING UNAVAILABLE")
                .setMessage("Registry validation failed closed. No binding was changed.")
                .setPositiveButton("OK", null).show()
            return
        }
        val repository = TextView(activity).apply {
            text = "REPOSITORY · ${VyomFactoryAutopolisBindingPolicy.TRUSTED_REPOSITORY_URL}"
            textSize = 12f
        }
        val shaInput = EditText(activity).apply {
            hint = "Exact 40-character lowercase SHA on ${VyomFactoryAutopolisBindingPolicy.BASE_BRANCH}"
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT
            isEnabled = false
            setText("")
        }
        val headStatus = TextView(activity).apply {
            text = "BRANCH HEAD · NOT FETCHED"
            textSize = 11f
        }
        var fetchedHead: String? = null
        val fetchHeadButton = Button(activity).apply {
            text = "FETCH CURRENT AUTOPOLIS MAIN HEAD"
            setOnClickListener {
                isEnabled = false
                text = "FETCHING GITHUB HEAD…"
                headStatus.text = "FETCHING ${VyomFactoryAutopolisBindingPolicy.BASE_BRANCH} FROM GITHUB…"
                Thread {
                    val result = runCatching {
                        VyomFactoryRepositoryClient().readBranchHead(
                            VyomFactoryAutopolisBindingPolicy.TRUSTED_REPOSITORY_URL,
                            VyomFactoryAutopolisBindingPolicy.BASE_BRANCH
                        )
                    }
                    activity.runOnUiThread {
                        if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                        isEnabled = true
                        text = "REFRESH AUTOPOLIS MAIN HEAD"
                        result.onSuccess { sha ->
                            fetchedHead = sha
                            shaInput.setText(sha)
                            headStatus.text = "GITHUB HEAD · ${VyomFactoryAutopolisBindingPolicy.BASE_BRANCH} · $sha"
                            onStatus("Fetched Autopolis main HEAD · ${sha.take(12)}")
                        }.onFailure { error ->
                            fetchedHead = null
                            shaInput.setText("")
                            headStatus.text = "BRANCH HEAD FETCH FAILED · ${error.message?.take(120) ?: error.javaClass.simpleName}"
                            onStatus("Autopolis branch HEAD fetch failed · ${error.message?.take(120) ?: error.javaClass.simpleName}")
                        }
                    }
                }.start()
            }
        }
        val currentLabel = TextView(activity).apply {
            text = existing?.let {
                "CURRENT BINDING · ${it.repositoryUrl}\n${it.commitSha}\n" +
                    it.allowedPaths.joinToString("\n")
            } ?: "CURRENT BINDING · NOT REGISTERED"
            textSize = 11f
        }
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 8, 28, 4)
            addView(repository, ViewGroup.LayoutParams(-1, -2))
            addView(fetchHeadButton, ViewGroup.LayoutParams(-1, -2))
            addView(headStatus, ViewGroup.LayoutParams(-1, -2))
            addView(shaInput, ViewGroup.LayoutParams(-1, -2))
            addView(currentLabel, ViewGroup.LayoutParams(-1, -2))
            addView(TextView(activity).apply {
                text = "SYSTEM ID · autopolis\nALLOWED ROOTS ·\n" +
                    VyomFactoryAutopolisBindingPolicy.ALLOWED_PATHS.joinToString("\n") +
                    "\nOWNER CONFIRMATION · required before binding or migration\nEXECUTION · draft PR only; no merge or deploy"
                textSize = 11f
                setPadding(0, 12, 0, 8)
            }, ViewGroup.LayoutParams(-1, -2))
        }
        val dialog = AlertDialog.Builder(activity)
            .setTitle("BIND AUTOPOLIS TEST REPOSITORY")
            .setMessage(
                "Vyom Factory tasks without a system marker target this repository. " +
                    "The binding pins the exact current main commit and fixed path allowlist. " +
                    "No repository write occurs during binding."
            )
            .setView(content)
            .setPositiveButton("REVIEW BINDING", null)
            .setNegativeButton("CANCEL", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val head = fetchedHead
                if (head.isNullOrBlank() || shaInput.text.toString() != head) {
                    headStatus.text = "FETCH THE CURRENT AUTOPOLIS MAIN HEAD BEFORE CONFIRMING"
                    return@setOnClickListener
                }
                val proposed = try {
                    VyomFactoryAutopolisBindingPolicy.createBinding(head, System.currentTimeMillis())
                } catch (error: Exception) {
                    headStatus.text = error.message ?: "Invalid Autopolis binding"
                    return@setOnClickListener
                }
                val current = try {
                    registry.get(VyomFactoryAutopolisBindingPolicy.SYSTEM_ID)
                } catch (error: Exception) {
                    onStatus("Autopolis binding registry is unreadable · ${error.javaClass.simpleName}")
                    return@setOnClickListener
                }
                val changed = current != null && (
                    current.repositoryUrl != proposed.repositoryUrl ||
                        current.commitSha != proposed.commitSha ||
                        current.allowedPaths != proposed.allowedPaths
                    )
                if (changed) {
                    AlertDialog.Builder(activity)
                        .setTitle("MIGRATE AUTOPOLIS BINDING")
                        .setMessage(
                            "CURRENT\n${current!!.repositoryUrl}\n${current.commitSha}\n\n" +
                                "NEW\n${proposed.repositoryUrl}\n${proposed.commitSha}\n\n" +
                                "Migration replaces the previous immutable Autopolis snapshot. " +
                                "Live-call authorization will be revoked. Confirm this exact change?"
                        )
                        .setPositiveButton("CONFIRM MIGRATION") { _, _ ->
                            try {
                                val saved = VyomFactoryAutopolisBindingPolicy.migrate(
                                    registry, current!!, proposed, ownerConfirmed = true
                                )
                                invalidateAuthorization()
                                onStatus("Autopolis binding migrated · ${saved.commitSha.take(12)} · owner confirmed")
                                dialog.dismiss()
                            } catch (error: Exception) {
                                onStatus("Autopolis migration rejected · ${error.message ?: error.javaClass.simpleName}")
                            }
                        }
                        .setNegativeButton("CANCEL", null)
                        .show()
                    return@setOnClickListener
                }
                AlertDialog.Builder(activity)
                    .setTitle("OWNER CONFIRMATION")
                    .setMessage(
                        "System: autopolis\nRepository: ${proposed.repositoryUrl}\n" +
                            "Base branch: ${VyomFactoryAutopolisBindingPolicy.BASE_BRANCH}\n" +
                            "Immutable SHA: ${proposed.commitSha}\nAllowed roots:\n" +
                            proposed.allowedPaths.joinToString("\n") +
                            "\n\nConfirm this exact owner-bound repository?"
                    )
                    .setPositiveButton("CONFIRM BINDING") { _, _ ->
                        try {
                            val saved = VyomFactoryAutopolisBindingPolicy.register(
                                registry, proposed, ownerConfirmed = true
                            )
                            invalidateAuthorization()
                            onStatus("Autopolis test repository bound · ${saved.commitSha.take(12)} · owner confirmed")
                            dialog.dismiss()
                        } catch (error: Exception) {
                            onStatus("Autopolis binding rejected · ${error.message ?: error.javaClass.simpleName}")
                        }
                    }
                    .setNegativeButton("CANCEL", null)
                    .show()
            }
        }
        dialog.show()
    }

    private fun invalidateAuthorization() {
        runCatching { VyomFactoryWorkerLiveCallAuthorizationStore(activity.applicationContext).revoke() }
        VyomFactoryWorkerReadmeVerificationCache.invalidate()
    }
}
