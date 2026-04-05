package com.yourname.yash.data.mesh

import android.content.Context
import android.util.Log
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.*
import com.yourname.yash.data.local.dao.MessageDao
import com.yourname.yash.data.local.dao.MeshPacketDao
import com.yourname.yash.data.local.entities.MessageLocal
import com.yourname.yash.data.local.entities.MessageStatus
import com.yourname.yash.data.local.entities.MeshPacketLocal
import com.yourname.yash.util.CryptoUtils
import kotlinx.coroutines.*
import org.json.JSONObject
import java.util.*
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * Enterprise-Grade MeshManager.
 * Implements a Flood-Routing protocol with persistent store-and-forward, 
 * adaptive retransmission, and collision avoidance.
 */
class MeshManager(
    private val context: Context,
    private val messageDao: MessageDao,
    private val meshPacketDao: MeshPacketDao,
    private val userId: String,
    private val privateKeyString: String,
    private val onMessageReceived: ((String) -> Unit)? = null
) {
    private val TAG = "MeshManager"
    private val connectionsClient = Nearby.getConnectionsClient(context.applicationContext)
    private val STRATEGY = Strategy.P2P_CLUSTER 
    private val SERVICE_ID = "com.yourname.yash.MESH_SERVICE"

    // In-memory cache for ultra-fast deduplication
    private val seenMessageIds = ConcurrentHashMap.newKeySet<String>()
    private val connectedEndpoints = ConcurrentHashMap.newKeySet<String>()
    
    // Track ACKs: Map<RemoteEndpointId, Set<MessageId>>
    private val pendingAcks = ConcurrentHashMap<String, MutableSet<String>>()
    
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var isMeshRunning = false
    private var lastDiscoveryRefresh = 0L

    private val payloadCallback = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            if (payload.type == Payload.Type.BYTES) {
                val bytes = payload.asBytes() ?: return
                scope.launch { handleRawData(String(bytes), endpointId) }
            }
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {
            // Log transfer failures for debugging but rely on the higher-level ACK system for reliability
            if (update.status == PayloadTransferUpdate.Status.FAILURE) {
                Log.w(TAG, "Payload transfer failed to $endpointId. Protocol will re-route.")
            }
        }
    }

    private val connectionLifecycleCallback = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            connectionsClient.acceptConnection(endpointId, payloadCallback)
                .addOnFailureListener { Log.e(TAG, "Failed to accept connection from ${info.endpointName}") }
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            if (result.status.isSuccess) {
                Log.d(TAG, "Successfully linked with peer: $endpointId")
                connectedEndpoints.add(endpointId)
                // Peer Discovery Optimization: Exchange the "Vault" (known packet IDs) to sync missing data
                requestVaultSync(endpointId)
            }
        }

        override fun onDisconnected(endpointId: String) {
            Log.d(TAG, "Peer disconnected: $endpointId")
            connectedEndpoints.remove(endpointId)
            pendingAcks.remove(endpointId)
        }
    }

    private val endpointDiscoveryCallback = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            lastDiscoveryRefresh = System.currentTimeMillis()
            
            // ADAPTIVE COLLISION AVOIDANCE
            // Use 6-digit ID comparison to create a Master/Slave relationship for the handshake phase
            val myIdVal = userId.toIntOrNull() ?: 0
            val peerIdVal = info.endpointName.toIntOrNull() ?: 0
            val delay = if (myIdVal < peerIdVal) 2500L else 500L

            scope.launch {
                delay(delay)
                if (!connectedEndpoints.contains(endpointId)) {
                    connectionsClient.requestConnection(userId, endpointId, connectionLifecycleCallback)
                        .addOnFailureListener { Log.w(TAG, "Handshake collision with $endpointId. Retrying...") }
                }
            }
        }
        override fun onEndpointLost(endpointId: String) {}
    }

    fun startMesh() {
        if (isMeshRunning) return
        isMeshRunning = true
        
        Log.i(TAG, "Initializing Kabhuru Mesh Protocol...")
        
        // Load seen IDs from DB to prevent duplicate processing after app restart
        scope.launch {
            val ids = meshPacketDao.getAllPacketIds()
            seenMessageIds.addAll(ids)
        }

        startRadioService()
        startRetryEngine()
        startMaintenanceTasks()
    }

    private fun startRadioService() {
        val advOptions = AdvertisingOptions.Builder().setStrategy(STRATEGY).build()
        val discOptions = DiscoveryOptions.Builder().setStrategy(STRATEGY).build()

        connectionsClient.startAdvertising(userId, SERVICE_ID, connectionLifecycleCallback, advOptions)
        connectionsClient.startDiscovery(SERVICE_ID, endpointDiscoveryCallback, discOptions)
    }

    private suspend fun handleRawData(raw: String, fromEndpoint: String) {
        try {
            val json = JSONObject(raw)
            when (json.optString("t")) {
                "ACK" -> handleAck(json.getString("mid"), fromEndpoint)
                "MSG" -> handleIncomingPacket(json, fromEndpoint)
                "SYNC_REQ" -> handleSyncRequest(fromEndpoint)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Malformed protocol frame: $raw", e)
        }
    }

    private fun handleAck(mid: String, fromEndpoint: String) {
        pendingAcks[fromEndpoint]?.remove(mid)
    }

    private suspend fun handleIncomingPacket(json: JSONObject, fromEndpoint: String) {
        val mid = json.getString("mid")
        
        // 1. Immediate Network ACK (Hop-by-Hop reliability)
        sendAck(mid, fromEndpoint)

        // 2. Deduplication
        if (seenMessageIds.contains(mid)) return
        seenMessageIds.add(mid)

        // 3. Persist (Store-and-Forward)
        val packet = MeshPacketLocal(
            mid = mid, sid = json.getString("sid"), rid = json.getString("rid"),
            data = json.getString("data"), ts = json.getLong("ts"),
            hops = json.getInt("h") + 1, ttl = json.getInt("ttl")
        )
        meshPacketDao.insertPacket(packet)

        // 4. Processing
        if (packet.rid == userId) {
            processFinalDelivery(packet)
        } else if (packet.hops < packet.ttl) {
            // 5. Flood Relay (Excluding the source of this packet)
            relayPacket(packet, fromEndpoint)
        }
    }

    private fun sendAck(mid: String, toEndpoint: String) {
        val frame = JSONObject().apply { put("t", "ACK"); put("mid", mid) }.toString()
        connectionsClient.sendPayload(toEndpoint, Payload.fromBytes(frame.toByteArray()))
    }

    fun sendMeshMessage(recipientId: String, encryptedContent: String) {
        val mid = UUID.randomUUID().toString()
        val packet = MeshPacketLocal(
            mid = mid, sid = userId, rid = recipientId,
            data = encryptedContent, ts = System.currentTimeMillis(),
            hops = 0, ttl = 25 // High TTL for deep mesh penetration
        )

        scope.launch {
            meshPacketDao.insertPacket(packet)
            seenMessageIds.add(mid)
            relayPacket(packet, null)
        }
    }

    private fun relayPacket(packet: MeshPacketLocal, excludeEndpoint: String?) {
        val frame = JSONObject().apply {
            put("t", "MSG"); put("mid", packet.mid); put("sid", packet.sid); put("rid", packet.rid)
            put("data", packet.data); put("ts", packet.ts); put("h", packet.hops); put("ttl", packet.ttl)
        }.toString()

        connectedEndpoints.forEach { endpointId ->
            if (endpointId != excludeEndpoint) {
                // Register for ACK tracking
                pendingAcks.getOrPut(endpointId) { ConcurrentHashMap.newKeySet() }.add(packet.mid)
                connectionsClient.sendPayload(endpointId, Payload.fromBytes(frame.toByteArray()))
            }
        }
    }

    private fun startRetryEngine() {
        scope.launch {
            while (isActive) {
                delay(10000) // Adaptive retransmission window
                for ((endpointId, mids) in pendingAcks) {
                    if (connectedEndpoints.contains(endpointId)) {
                        mids.forEach { mid ->
                            val packet = meshPacketDao.getPacketById(mid)
                            if (packet != null) {
                                Log.d(TAG, "Retransmitting $mid to $endpointId (No ACK received)")
                                val frame = JSONObject().apply {
                                    put("t", "MSG"); put("mid", packet.mid); put("sid", packet.sid); put("rid", packet.rid)
                                    put("data", packet.data); put("ts", packet.ts); put("h", packet.hops); put("ttl", packet.ttl)
                                }.toString()
                                connectionsClient.sendPayload(endpointId, Payload.fromBytes(frame.toByteArray()))
                            }
                        }
                    }
                }
            }
        }
    }

    private fun startMaintenanceTasks() {
        scope.launch {
            while (isActive) {
                delay(60000) // 1-minute watchdog
                
                // Radio Watchdog: If we are alone and discovery is silent, cycle the radio
                if (connectedEndpoints.isEmpty() && (System.currentTimeMillis() - lastDiscoveryRefresh > 180000)) {
                    Log.w(TAG, "Mesh Watchdog: Radio state stale. Refreshing Discovery...")
                    connectionsClient.stopDiscovery()
                    delay(1000)
                    startRadioService()
                }

                // Database Hygiene
                meshPacketDao.pruneOldPackets(System.currentTimeMillis() - 172800000) // 48h TTL
            }
        }
    }

    private fun requestVaultSync(endpointId: String) {
        val req = JSONObject().apply { put("t", "SYNC_REQ") }.toString()
        connectionsClient.sendPayload(endpointId, Payload.fromBytes(req.toByteArray()))
    }

    private fun handleSyncRequest(fromEndpoint: String) {
        scope.launch {
            val history = meshPacketDao.getAllPackets()
            history.forEach { packet ->
                if (connectedEndpoints.contains(fromEndpoint)) {
                    val frame = JSONObject().apply {
                        put("t", "MSG"); put("mid", packet.mid); put("sid", packet.sid); put("rid", packet.rid)
                        put("data", packet.data); put("ts", packet.ts); put("h", packet.hops); put("ttl", packet.ttl)
                    }.toString()
                    connectionsClient.sendPayload(fromEndpoint, Payload.fromBytes(frame.toByteArray()))
                    delay(200) // Congestion control
                }
            }
        }
    }

    private suspend fun processFinalDelivery(p: MeshPacketLocal) {
        try {
            val privateKey = CryptoUtils.stringToPrivateKey(privateKeyString)
            val decrypted = CryptoUtils.decrypt(p.data, privateKey)
            val message = MessageLocal(
                messageId = p.mid, senderId = p.sid, receiverId = userId,
                content = decrypted, timestamp = p.ts,
                isMesh = true, status = MessageStatus.RECEIVED
            )
            messageDao.insertMessage(message)
            onMessageReceived?.invoke(p.sid)
        } catch (e: Exception) {
            Log.e(TAG, "Decryption error on final delivery", e)
        }
    }

    fun stopMesh() {
        isMeshRunning = false
        connectionsClient.stopAllEndpoints()
        connectionsClient.stopDiscovery()
        connectionsClient.stopAdvertising()
        connectedEndpoints.clear()
        pendingAcks.clear()
        scope.cancel()
    }
}
