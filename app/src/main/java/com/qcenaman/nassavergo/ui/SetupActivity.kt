package com.qcenaman.nassavergo.ui

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.qcenaman.nassavergo.Account
import com.qcenaman.nassavergo.Client
import com.qcenaman.nassavergo.core.Go
import java.util.concurrent.Executors

/** The NasSaver login and the TV's addresses; nothing is saved until NasSaver accepts them. */
class SetupActivity : Activity() {
    private lateinit var account: Account
    private val io = Executors.newSingleThreadExecutor()
    private lateinit var user: EditText
    private lateinit var pass: EditText
    private lateinit var home: EditText
    private lateinit var away: EditText
    private lateinit var status: TextView

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        account = Account(this)
        val saved = account.password != null
        user = field("Username", InputType.TYPE_CLASS_TEXT).apply { setText(account.user) }
        pass = field(if (saved) "Saved (leave empty to keep it)" else "Password", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        home = field("192.168.1.108:8080", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI).apply { setText(account.addresses.getOrNull(0)) }
        away = field("afonsinho-tv.tail90c428.ts.net:8080", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI).apply { setText(account.addresses.getOrNull(1)) }
        status = text("", 15f, Ui.BAD)
        val note = intent.getStringExtra(EXTRA_NOTE)
        val save = button("Save and connect").apply { setOnClickListener { save() } }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
            addView(text("NasSaver Go", 26f))
            addView(text(note ?: "Log in with your NasSaver username and password. They stay on this phone, the password encrypted.", 15f, if (note != null) Ui.BAD else Ui.MUTED))
            listOf("Username" to user, "Password" to pass, "Address at home" to home, "Address away (Tailscale)" to away).forEach { (label, f) ->
                addView(text(label, 14f, Ui.MUTED).apply { setPadding(0, dp(16), 0, dp(2)) })
                addView(f)
            }
            addView(status.apply { setPadding(0, dp(12), 0, dp(12)) })
            addView(save)
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Ui.BG)
            addView(box)
            clearOfSystemBars()
        })
    }

    override fun onDestroy() {
        io.shutdown()
        super.onDestroy()
    }

    private fun field(hint: String, type: Int) = EditText(this).apply {
        this.hint = hint
        inputType = type
        isSingleLine = true
        setTextColor(Ui.FG)
        setHintTextColor(Ui.MUTED)
    }

    private fun save() {
        val typed = listOf(home, away).map { it.text.toString() }.filter { it.isNotBlank() }
        val addresses = typed.mapNotNull(Go::normalize)
        val name = user.text.toString().trim()
        val password = pass.text.toString().ifEmpty { account.password.orEmpty() }
        val problem = when {
            addresses.isEmpty() || addresses.size != typed.size -> "Check the addresses: like 192.168.1.108:8080 or afonsinho-tv.tail90c428.ts.net:8080"
            name.isEmpty() || password.isEmpty() -> "Enter the username and password."
            else -> null
        }
        status.text = problem ?: "Connecting…"
        if (problem != null) return
        io.execute {
            val result = runCatching {
                val c = Client(addresses, Go.basicAuth(name, password))
                val base = c.base()
                check(c.loginWorks(base)) { "Wrong username or password" }
                base
            }
            runOnUiThread {
                result.onSuccess { base ->
                    account.user = name
                    account.password = password
                    account.addresses = addresses
                    account.current = base
                    startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
                    finish()
                }.onFailure { status.text = it.message ?: "Could not connect" }
            }
        }
    }

    companion object {
        const val EXTRA_NOTE = "note"
    }
}
