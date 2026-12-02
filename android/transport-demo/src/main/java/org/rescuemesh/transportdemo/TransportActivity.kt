package org.rescuemesh.transportdemo

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.rescuemesh.sdk.NearbyMeshTransport
import org.rescuemesh.sdk.NearbyPermissions
import org.rescuemesh.sdk.Peer
import org.rescuemesh.sdk.PeerPhase
import org.rescuemesh.sdk.SessionPhase
import org.rescuemesh.sdk.TransportEvent
import org.rescuemesh.sdk.TransportState
import org.rescuemesh.sdk.TRANSPORT_DEMO_SERVICE_ID
import kotlin.random.Random
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class TransportActivity : Activity() {
    private val scope = MainScope()
    private lateinit var transport: NearbyMeshTransport
    private lateinit var status: TextView
    private lateinit var permissions: TextView
    private lateinit var name: EditText
    private lateinit var message: EditText
    private lateinit var start: Button
    private lateinit var stop: Button
    private lateinit var settings: Button
    private lateinit var peerList: LinearLayout
    private lateinit var eventLog: TextView
    private val entries = ArrayDeque<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        transport = NearbyMeshTransport(this, TRANSPORT_DEMO_SERVICE_ID)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(24))
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(content)
            setOnApplyWindowInsetsListener { view, inset ->
                @Suppress("DEPRECATION")
                view.setPadding(
                    inset.systemWindowInsetLeft, inset.systemWindowInsetTop,
                    inset.systemWindowInsetRight, inset.systemWindowInsetBottom,
                )
                inset
            }
        }
        setContentView(scroll)

        content.addView(label("RescueMesh transport test", 23f))
        content.addView(label("Keep both phones on this screen. Use test messages only."))
        name = EditText(this).apply {
            hint = "Device display name"
            isSingleLine = true
            setText(savedInstanceState?.getString("displayName") ?: "Phone ${Random.nextInt(100, 1000)}")
        }
        content.addView(name)
        status = label("")
        content.addView(status)
        permissions = label("")
        content.addView(permissions)
        start = button("Start session", ::requestStart)
        stop = button("Stop session", transport::stop)
        settings = button("Open app settings") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
        content.addView(start)
        content.addView(stop)
        content.addView(settings)
        message = EditText(this).apply {
            hint = "Test message"
            isSingleLine = true
            setText("Offline test")
        }
        content.addView(message)
        content.addView(label("Nearby peers", 18f))
        peerList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(peerList)
        content.addView(label("Connection and transfer log", 18f))
        eventLog = label("")
        content.addView(eventLog)
        scope.launch { transport.state.collect(::render) }
        scope.launch { transport.events.collect(::showEvent) }
    }

    override fun onResume() {
        super.onResume()
        renderPermissions()
    }

    override fun onStop() {
        super.onStop()
        transport.stop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("displayName", name.text.toString())
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun requestStart() {
        val missing = NearbyPermissions.missing(this)
        if (missing.isEmpty()) {
            transport.start(name.text.toString())
            return
        }
        val location = listOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
        val toRequest = if (missing.any { it in location }) (missing + location).distinct() else missing
        requestPermissions(toRequest.toTypedArray(), PERMISSION_REQUEST)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, results)
        if (requestCode != PERMISSION_REQUEST) return
        renderPermissions()
        if (NearbyPermissions.missing(this).isEmpty()) transport.start(name.text.toString())
    }

    private fun renderPermissions() {
        val granted = NearbyPermissions.missing(this).isEmpty()
        permissions.text = if (granted) {
            "Nearby permissions granted."
        } else {
            "Nearby permissions are required. Tap Start to request them, or enable them in app settings."
        }
        settings.visibility = if (granted) View.GONE else View.VISIBLE
    }

    private fun render(state: TransportState) {
        status.text = state.error ?: when (state.session) {
            SessionPhase.IDLE -> "Session stopped"
            SessionPhase.STARTING -> "Starting Nearby Connections…"
            SessionPhase.ACTIVE -> "Session active. Discovering nearby phones."
        }
        start.isEnabled = state.session == SessionPhase.IDLE
        stop.isEnabled = state.session != SessionPhase.IDLE
        name.isEnabled = start.isEnabled
        renderPermissions()
        peerList.removeAllViews()
        if (state.peers.isEmpty()) peerList.addView(label("No peers yet."))
        state.peers.forEach(::renderPeer)
    }

    private fun renderPeer(peer: Peer) {
        peerList.addView(label("${peer.displayName} · ${peer.phase.name.lowercase()}"))
        when (peer.phase) {
            PeerPhase.DISCOVERED -> peerList.addView(button("Connect to ${peer.displayName}") {
                transport.connect(peer.id)
            })
            PeerPhase.VERIFYING -> {
                peerList.addView(label("Compare this code on both devices: ${peer.verificationCode}"))
                peerList.addView(button("Codes match for ${peer.displayName}") {
                    transport.confirmConnection(peer.id, true)
                })
                peerList.addView(button("Reject ${peer.displayName}") {
                    transport.confirmConnection(peer.id, false)
                })
            }
            PeerPhase.CONNECTED -> {
                peerList.addView(button("Send to ${peer.displayName}") {
                    transport.send(peer.id, message.text.toString().toByteArray(Charsets.UTF_8))
                })
                peerList.addView(button("Disconnect ${peer.displayName}") {
                    transport.disconnect(peer.id)
                })
            }
            PeerPhase.CONNECTING -> Unit
        }
    }

    private fun showEvent(event: TransportEvent) {
        val line = when (event) {
            is TransportEvent.Received -> "Received from ${peerName(event.peerId)}: ${event.bytes.toString(Charsets.UTF_8)}"
            is TransportEvent.Sent -> "Transfer completed to ${peerName(event.peerId)}"
            is TransportEvent.Error -> event.message
        }
        if (entries.size == 12) entries.removeFirst()
        entries.addLast(line)
        eventLog.text = entries.joinToString("\n")
    }

    private fun peerName(id: String) = transport.state.value.peers.firstOrNull { it.id == id }?.displayName ?: id

    private fun label(value: String, size: Float = 16f) = TextView(this).apply {
        text = value
        textSize = size
        setPadding(0, dp(8), 0, dp(4))
    }

    private fun button(value: String, action: () -> Unit) = Button(this).apply {
        text = value
        isAllCaps = false
        setOnClickListener { action() }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val PERMISSION_REQUEST = 1
    }
}
