package com.bakaroo.bingogateway

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.work.*
import com.bakaroo.bingogateway.data.PaymentEvent
import com.bakaroo.bingogateway.data.EventPayload
import com.bakaroo.bingogateway.sync.GatewaySyncWorker
import com.bakaroo.bingogateway.sync.GatewayHeartbeatWorker
import com.bakaroo.bingogateway.sync.GatewayApi
import com.bakaroo.bingogateway.sync.GatewayEnrollmentApi
import com.bakaroo.bingogateway.security.CryptoVault
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

private enum class GatewayDestination {
    STATUS,
    EVENTS,
    DEVICE_SETUP,
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        setContent { MaterialTheme(colorScheme = lightColorScheme(primary = androidx.compose.ui.graphics.Color(0xFFB7522F))) { GatewayScreen() } }
    }

    override fun onResume() {
        super.onResume()
        enqueueHeartbeat()
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable private fun GatewayScreen() {
        val app = gateway
        val scope = rememberCoroutineScope()
        var config by remember { mutableStateOf(app.config()) }
        var pendingEnrollment by remember { mutableStateOf(app.pendingEnrollmentRequest()) }
        var pendingEnrollmentUnavailable by remember {
            mutableStateOf(app.hasPendingEnrollmentRequest() && app.pendingEnrollmentRequest() == null)
        }
        var deviceName by remember {
            mutableStateOf(pendingEnrollment?.displayName ?: "Sunset Gateway Device")
        }
        var invitationToken by remember {
            mutableStateOf(pendingEnrollment?.invitationToken ?: "")
        }
        var pendingRotation by remember { mutableStateOf(app.pendingRotation()) }
        var pendingEnrollmentKey by remember { mutableStateOf(app.pendingEnrollmentKey()) }
        var confirmRotateCredential by remember { mutableStateOf(false) }
        var confirmResetPendingEnrollment by remember { mutableStateOf(false) }
        var enrollmentInProgress by remember { mutableStateOf(false) }
        var events by remember { mutableStateOf(emptyList<PaymentEvent>()) }
        var counts by remember { mutableStateOf(intArrayOf(0, 0, 0, 0, 0, 0, 0)) }
        var lastEventDelivery by remember { mutableStateOf<Long?>(null) }
        var lastSuccessfulSync by remember { mutableStateOf(app.lastSuccessfulSync()) }
        var lastSuccessfulHeartbeat by remember { mutableStateOf(app.lastSuccessfulHeartbeat()) }
        var diagnostic by remember { mutableStateOf(app.lastDiagnostic()) }
        var enrollmentError by remember { mutableStateOf<String?>(null) }
        var message by remember { mutableStateOf("") }
        var confirmClearCredentials by remember { mutableStateOf(false) }
        var destinationName by rememberSaveable { mutableStateOf(GatewayDestination.STATUS.name) }
        val destination = GatewayDestination.valueOf(destinationName)
        var smsGranted by remember { mutableStateOf(ContextCompat.checkSelfPermission(this, Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED) }
        val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { smsGranted = it }

        BackHandler(enabled = destination != GatewayDestination.STATUS) {
            destinationName = GatewayDestination.STATUS.name
        }

        suspend fun refresh() {
            val dao = app.database.events()
            counts = intArrayOf(
                dao.totalCount(),
                dao.queuedCount(),
                dao.failedCount(),
                dao.temporarilyBlockedCount(),
                dao.reviewRequiredCount(),
                dao.permanentlyInvalidCount(),
                dao.deliveredCount(),
            )
            events = dao.recent(30)
            lastEventDelivery = dao.lastDeliveredAt()
            lastSuccessfulSync = app.lastSuccessfulSync()
            lastSuccessfulHeartbeat = app.lastSuccessfulHeartbeat()
            config = app.config()
            pendingEnrollment = app.pendingEnrollmentRequest()
            pendingEnrollmentUnavailable =
                app.hasPendingEnrollmentRequest() && pendingEnrollment == null
            diagnostic = app.lastDiagnostic()
            smsGranted = ContextCompat.checkSelfPermission(
                this@MainActivity,
                Manifest.permission.RECEIVE_SMS,
            ) == PackageManager.PERMISSION_GRANTED
        }
        LaunchedEffect(Unit) { while (true) { refresh(); delay(5_000) } }
        val savedConfigurationUnverified = config == null && app.hasStoredConfig()

        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            when (destination) {
                                GatewayDestination.STATUS -> "Sunset Bingo • Payment Gateway"
                                GatewayDestination.EVENTS -> "Payment events"
                                GatewayDestination.DEVICE_SETUP -> "Device setup"
                            },
                        )
                    },
                    navigationIcon = {
                        if (destination != GatewayDestination.STATUS) {
                            IconButton(onClick = { destinationName = GatewayDestination.STATUS.name }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Back",
                                )
                            }
                        }
                    },
                )
            },
        ) { pad ->
            LazyColumn(
                Modifier.fillMaxSize().padding(pad).padding(16.dp).testTag("gateway-screen-list"),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (destination == GatewayDestination.DEVICE_SETUP) {
                item { Text("Company device operations", style = MaterialTheme.typography.titleMedium) }
                item {
                    Card { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Device registration", style = MaterialTheme.typography.titleLarge)
                        Text("Environment: ${GatewayEnvironment.name}")
                        Text(when {
                            config?.environmentConflict == true -> "Backend environment conflict"
                            savedConfigurationUnverified -> "Saved configuration requires recovery"
                            config?.credentialRevoked == true -> "Credential revoked by server"
                            config?.configured == true -> "Enrolled • ${config?.deviceId}"
                            pendingEnrollment != null || pendingEnrollmentUnavailable -> "Enrollment needs attention"
                            else -> "Not provisioned"
                        })
                        if (config?.environmentConflict == true || savedConfigurationUnverified) {
                            Text(
                                if (config?.environmentConflict == true) {
                                    "The saved device registration belongs to another backend environment. " +
                                        "Payment synchronization is disabled; the registration and queued events are preserved. " +
                                        "Install the matching environment build or contact an Admin for authorized recovery."
                                } else {
                                    "The saved configuration could not be verified. Payment synchronization is paused; " +
                                        "saved credentials and queued events are preserved. Contact an Admin for authorized recovery."
                                },
                                color = MaterialTheme.colorScheme.error,
                            )
                        } else if (pendingEnrollmentUnavailable) {
                            Text(
                                "An interrupted enrollment record cannot be decrypted. Do not start another enrollment; " +
                                    "ask an Admin to check for and revoke any device created by the original invitation.",
                                color = MaterialTheme.colorScheme.error,
                            )
                            OutlinedButton(onClick = { confirmResetPendingEnrollment = true }) {
                                Text("Reset after Admin recovery")
                            }
                        } else if (config?.configured != true) {
                            if (pendingEnrollment != null) {
                                Text(
                                    "Enrollment is incomplete. The invitation and device key are saved securely. " +
                                        "Retry enrollment recovery with those same details. Ask an Admin to check " +
                                        "the device record before resetting this attempt.",
                                )
                            }
                            enrollmentError?.let { error ->
                                Surface(
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    shape = MaterialTheme.shapes.small,
                                ) {
                                    Text(
                                        error,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    )
                                }
                            }
                            OutlinedTextField(
                                deviceName,
                                { deviceName = it },
                                label = { Text("Company device name") },
                                enabled = pendingEnrollment == null,
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                invitationToken, { invitationToken = it },
                                label = { Text("Admin enrollment invitation") },
                                supportingText = { Text("Single-use invitation; expires after 10 minutes.") },
                                visualTransformation = PasswordVisualTransformation(),
                                enabled = pendingEnrollment == null,
                                singleLine = true, modifier = Modifier.fillMaxWidth(),
                            )
                            Button(
                                enabled = !enrollmentInProgress
                                    && (pendingEnrollment == null
                                        || pendingEnrollmentKey?.keyId == pendingEnrollment?.signingKeyId),
                                onClick = {
                                val savedRequest = pendingEnrollment
                                val enrollmentName = savedRequest?.displayName ?: deviceName.trim()
                                val token = savedRequest?.invitationToken ?: invitationToken.trim()
                                if (token.isBlank() || enrollmentName.isBlank()) {
                                    message = "Enter the Admin invitation and device name"
                                } else {
                                    enrollmentError = null
                                    message = ""
                                    enrollmentInProgress = true
                                    scope.launch {
                                        try {
                                            val signingKey = pendingEnrollmentKey ?: withContext(Dispatchers.IO) {
                                                app.crypto.createSigningKey()
                                            }.also {
                                                app.savePendingEnrollmentKey(it)
                                                pendingEnrollmentKey = it
                                            }
                                            val enrollmentRequest = savedRequest ?: PendingGatewayEnrollment(
                                                token,
                                                enrollmentName,
                                                BuildConfig.VERSION_NAME,
                                                signingKey.keyId,
                                            ).also {
                                                app.savePendingEnrollmentRequest(it)
                                                pendingEnrollment = it
                                                invitationToken = it.invitationToken
                                                deviceName = it.displayName
                                            }
                                            check(signingKey.keyId == enrollmentRequest.signingKeyId) {
                                                "PENDING_ENROLLMENT_KEY_MISMATCH"
                                            }
                                            val enrollment = withContext(Dispatchers.IO) {
                                                GatewayEnrollmentApi().enroll(
                                                    enrollmentRequest.invitationToken,
                                                    enrollmentRequest.displayName,
                                                    enrollmentRequest.applicationVersion,
                                                    signingKey,
                                                )
                                            }
                                            val enrolledConfig = GatewayConfig(
                                                deviceId = enrollment.deviceId,
                                                credentialKeyId = enrollment.credentialKeyId,
                                                signingKeyAlias = signingKey.alias,
                                                allowedSenderIds = emptySet(),
                                                paymentProvider = enrollment.paymentProvider,
                                                receivingBankAccountId = enrollment.receivingBankAccountId,
                                                authorizedSubscriptionId = enrollment.receivingSubscriptionId,
                                                singleSimAuthorized = enrollment.singleSimAuthorized,
                                                assignmentVersion = enrollment.assignmentVersion,
                                            )
                                            withContext(Dispatchers.IO) { app.saveEnrolledConfig(enrolledConfig) }
                                            pendingEnrollmentKey = null
                                            pendingEnrollment = null
                                            pendingEnrollmentUnavailable = false
                                            enrollmentError = null
                                            config = app.config()
                                            invitationToken = ""
                                            enqueueSync(heartbeat = true)
                                            message = "Device enrolled; signed heartbeat queued"
                                        } catch (failure: Exception) {
                                            enrollmentError = enrollmentFailureMessage(failure)
                                            message = enrollmentError.orEmpty()
                                        } finally {
                                            enrollmentInProgress = false
                                        }
                                    }
                                }
                            }) {
                                Text(when {
                                    enrollmentInProgress -> "Enrollment in progress"
                                    pendingEnrollment == null -> "Enroll this device"
                                    else -> "Retry enrollment recovery"
                                })
                            }
                            if (pendingEnrollment != null || pendingEnrollmentUnavailable) {
                                OutlinedButton(onClick = { confirmResetPendingEnrollment = true }) {
                                    Text("Reset after Admin recovery")
                                }
                            }
                        } else {
                            Text("Device-bound P-256 signing key • key ID ${config?.credentialKeyId?.take(12)}…")
                            OutlinedButton(onClick = { confirmRotateCredential = true }) {
                                Text(if (pendingRotation == null) "Rotate device credential"
                                    else "Retry pending credential rotation")
                            }
                        }
                        if (config != null && config?.environmentConflict != true) {
                            OutlinedButton(onClick = { confirmClearCredentials = true }) {
                                Text("Clear local credentials")
                            }
                            Text("Clearing local credentials does not revoke the server device; an Admin must revoke it.")
                        }
                        if (!smsGranted) Button(onClick = { permission.launch(Manifest.permission.RECEIVE_SMS) }) { Text("Grant payment SMS receive permission") }
                        Text("SMS permission: ${if (smsGranted) "Granted" else "Not granted"}")
                        Text(
                            "Provider SMS configuration: ${when {
                                config?.providerConfigurationValid == true -> "Active"
                                (config?.providerConfigurationVersion ?: 0) > 0
                                    && config?.providerEnabled == false -> "Disabled by Admin"
                                else -> "Unavailable; sync required"
                            }}",
                        )
                        if ((config?.providerConfigurationVersion ?: 0) > 0) {
                            Text(
                                "Authorized SMS sender IDs: ${config?.allowedSenderIds?.sorted()?.joinToString().orEmpty()}",
                            )
                            Text(
                                "Currency: ${config?.providerCurrency} • Timezone: ${config?.providerTimezone}",
                            )
                        }
                    } }
                }
                if (config?.receivingBankAccountId != null) {
                    item {
                        Card {
                            Column(
                                Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text("Receiving account assignment", style = MaterialTheme.typography.titleLarge)
                                Text(
                                    "${config?.paymentProvider} • account ID ${config?.receivingBankAccountId}",
                                )
                                Text("Assignment version ${config?.assignmentVersion}")
                                Text(
                                    config?.authorizedSubscriptionId?.let { "Authorized SIM subscription ID: $it" }
                                        ?: if (config?.singleSimAuthorized == true) {
                                            "Administrator-authorized single-SIM device"
                                        } else {
                                            "No unambiguous receiving SIM assignment"
                                        },
                                )
                                if (config?.receivingAssignmentConfigured != true) {
                                    Text(
                                        "Ask an Admin to assign a receiving SIM or explicitly authorize a single-SIM device. " +
                                            "Events are held for review until this is configured.",
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                } else {
                                    Text("Receiving assignment is controlled by an Admin and refreshed by signed heartbeat.")
                                }
                            }
                        }
                    }
                }
                }
                if (destination == GatewayDestination.STATUS) {
                item {
                    val deviceSetupNeedsAttention =
                        config?.environmentConflict == true ||
                            savedConfigurationUnverified ||
                            config?.credentialRevoked == true ||
                            config?.configured != true
                    Card { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Gateway status", style = MaterialTheme.typography.titleLarge)
                        Text(
                            when {
                                config?.environmentConflict == true || savedConfigurationUnverified ->
                                    "Configuration needs recovery"
                                config?.credentialRevoked == true -> "Device credential revoked"
                                config?.configured != true -> "Device setup required"
                                !smsGranted -> "SMS permission required"
                                config?.providerConfigurationValid != true ->
                                    "Provider configuration unavailable"
                                config?.receivingAssignmentConfigured != true ->
                                    "Receiving SIM assignment required"
                                !isOnline() -> "Offline • events will wait for connectivity"
                                else -> "Ready to receive payment messages"
                            },
                            style = MaterialTheme.typography.titleMedium,
                        )
                        if (deviceSetupNeedsAttention) {
                            Button(onClick = { destinationName = GatewayDestination.DEVICE_SETUP.name }) {
                                Text("Manage device")
                            }
                        } else {
                            TextButton(onClick = { destinationName = GatewayDestination.DEVICE_SETUP.name }) {
                                Text("Manage device")
                            }
                        }
                        Text("Connection: ${if (isOnline()) "Online" else "Offline"}")
                        Text("Registration: ${when {
                            config?.credentialRevoked == true -> "CREDENTIAL REVOKED"
                            config?.configured == true -> "ENROLLED"
                            pendingEnrollment != null || pendingEnrollmentUnavailable -> "ENROLLMENT INCOMPLETE"
                            else -> "NOT PROVISIONED"
                        }}")
                        Text("Environment: ${GatewayEnvironment.name}")
                        Text("SMS permission: ${if (smsGranted) "Granted" else "Not granted"}")
                        Text(
                            "Provider configuration: ${
                                if (config?.providerConfigurationValid == true) "Active" else "Unavailable"
                            }",
                        )
                        Text(
                            "Receiving assignment: ${
                                if (config?.receivingAssignmentConfigured == true) "Ready" else "Needs Admin"
                            }",
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatusMetric("Candidates", counts[0], Modifier.weight(1f))
                            StatusMetric("Review", counts[4], Modifier.weight(1f))
                            StatusMetric("Delivered", counts[6], Modifier.weight(1f))
                        }
                        Text("Queued: ${counts[1]}   Retrying: ${counts[2]}   Temporarily blocked: ${counts[3]}")
                        Text("Permanently invalid: ${counts[5]}")
                        Text("Last successful synchronization: ${lastSuccessfulSync?.let { DateFormat.getDateTimeInstance().format(Date(it)) } ?: "Never"}")
                        Text("Last event delivery: ${lastEventDelivery?.let { DateFormat.getDateTimeInstance().format(Date(it)) } ?: "Never"}")
                        Text("Last heartbeat: ${lastSuccessfulHeartbeat?.let { DateFormat.getDateTimeInstance().format(Date(it)) } ?: "Never"}")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { enqueueSync(heartbeat = true); message = "Sync and heartbeat queued" }) { Text("Sync now") }
                            OutlinedButton(
                                enabled = counts[1] > 0 || counts[2] > 0,
                                onClick = { enqueueSync(heartbeat = false); message = "Retry queued events" },
                            ) { Text("Retry queue") }
                        }
                        if (message.isNotBlank()) {
                            Text(
                                gatewayMessageForDisplay(message),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Text(
                            "Diagnostics: ${GatewayEnvironment.backendHost} • app ${BuildConfig.VERSION_NAME} • " +
                                "event payloads encrypted • SMS bodies are not retained",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        diagnostic?.let {
                            Text(
                                "Last diagnostic: ${gatewayMessageForDisplay(it)}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    } }
                }
                    item {
                        NavigationCard(
                            title = "Payment events",
                            details = "${counts[0]} candidates • ${counts[4]} need review • ${counts[6]} delivered",
                            action = "View event history",
                            onClick = { destinationName = GatewayDestination.EVENTS.name },
                        )
                    }
                    item { Text("Latest activity", style = MaterialTheme.typography.titleLarge) }
                    if (events.isEmpty()) {
                        item { Text("No payment messages have been received yet.") }
                    }
                    items(events.take(3), key = { it.eventId }) { event ->
                        EventRow(
                            event,
                            runCatching {
                                EventPayload.decode(app.crypto.decrypt(event.encryptedPayload))
                            }.getOrNull(),
                            showRetry = false,
                        ) {}
                    }
                    item {
                        TextButton(onClick = { destinationName = GatewayDestination.EVENTS.name }) {
                            Text("View all payment events")
                        }
                    }
                }
                if (destination == GatewayDestination.EVENTS) {
                    item {
                        Text("Recent payment events (reference masked)", style = MaterialTheme.typography.titleLarge)
                    }
                    item {
                        Text(
                            "Showing the latest ${events.size} of ${counts[0]} local events. " +
                                "Delivered means unverified evidence reached the backend; it is not payment settlement.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (events.isEmpty()) {
                        item { Text("No payment messages have been received yet.") }
                    }
                    items(events, key = { it.eventId }) { event ->
                        EventRow(
                            event,
                            runCatching {
                                EventPayload.decode(app.crypto.decrypt(event.encryptedPayload))
                            }.getOrNull(),
                        ) {
                            scope.launch {
                                if (app.database.events().authorizedRetry(event.eventId) == 1) {
                                    message = "Authorized retry queued; original payment evidence is unchanged"
                                    enqueueSync(heartbeat = false)
                                } else {
                                    message = "This event is not eligible for retry; Admin review is required"
                                }
                            }
                        }
                    }
                }
            }
        }

        if (confirmRotateCredential) {
            AlertDialog(
                onDismissRequest = { confirmRotateCredential = false },
                title = { Text("Rotate device credential?") },
                text = { Text("A new P-256 key will be registered. The old key is accepted only during the short rotation window.") },
                confirmButton = {
                    TextButton(onClick = {
                        confirmRotateCredential = false
                        val currentConfig = config
                        if (currentConfig == null) {
                            message = "DEVICE_CONFIGURATION_UNAVAILABLE"
                        } else {
                            scope.launch {
                                try {
                                    val nextKey = pendingRotation ?: withContext(Dispatchers.IO) {
                                        app.crypto.createSigningKey()
                                    }.also {
                                        app.savePendingRotation(it)
                                        pendingRotation = it
                                    }
                                    val responseKeyId = withContext(Dispatchers.IO) {
                                        GatewayApi(currentConfig).rotateCredential(nextKey.publicKeyBase64)
                                    }
                                    check(responseKeyId == nextKey.keyId) {
                                        "CREDENTIAL_ROTATION_RESPONSE_INVALID"
                                    }
                                    val updatedConfig = currentConfig.copy(
                                        credentialKeyId = responseKeyId,
                                        signingKeyAlias = nextKey.alias,
                                    )
                                    withContext(Dispatchers.IO) { app.saveConfig(updatedConfig) }
                                    app.clearPendingRotation(deleteKey = false)
                                    app.crypto.deleteSigningKey(currentConfig.signingKeyAlias)
                                    pendingRotation = null
                                    config = app.config()
                                    enqueueSync(heartbeat = true)
                                    message = "Device credential rotated successfully"
                                } catch (failure: Exception) {
                                    message = (failure as? com.bakaroo.bingogateway.sync.GatewayHttpException)
                                        ?.safeCode ?: "CREDENTIAL_ROTATION_FAILED"
                                }
                            }
                        }
                    }) { Text("Rotate") }
                },
                dismissButton = {
                    TextButton(onClick = { confirmRotateCredential = false }) { Text("Cancel") }
                },
            )
        }

        if (confirmResetPendingEnrollment) {
            AlertDialog(
                onDismissRequest = { confirmResetPendingEnrollment = false },
                title = { Text("Reset interrupted enrollment?") },
                text = {
                    Text(
                        "Continue only after an Admin confirms the original invitation did not create a device, " +
                            "or has revoked the orphan device. This removes the saved invitation and pending " +
                            "signing key; queued payment events are not deleted.",
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        try {
                            app.clearPendingEnrollmentRequest()
                            app.clearPendingEnrollmentKey()
                            pendingEnrollment = null
                            pendingEnrollmentKey = null
                            pendingEnrollmentUnavailable = false
                            invitationToken = ""
                            deviceName = "Sunset Gateway Device"
                            message = "Pending enrollment reset after Admin recovery"
                        } catch (_: Exception) {
                            message = "PENDING_ENROLLMENT_RESET_FAILED"
                        }
                        confirmResetPendingEnrollment = false
                    }) { Text("Reset enrollment") }
                },
                dismissButton = {
                    TextButton(onClick = { confirmResetPendingEnrollment = false }) { Text("Cancel") }
                },
            )
        }

        if (confirmClearCredentials) {
            AlertDialog(
                onDismissRequest = { confirmClearCredentials = false },
                title = { Text("Clear local gateway credentials?") },
                text = { Text("Queued events will remain on this device. Ask an Admin to revoke the server credential separately.") },
                confirmButton = {
                    TextButton(onClick = {
                        app.clearLocalCredentials()
                        config = null
                        invitationToken = ""
                        pendingRotation = null
                        pendingEnrollmentKey = null
                        message = "Local credentials cleared; queued events were preserved"
                        confirmClearCredentials = false
                    }) { Text("Clear") }
                },
                dismissButton = {
                    TextButton(onClick = { confirmClearCredentials = false }) { Text("Cancel") }
                },
            )
        }
    }

    @Composable
    private fun NavigationCard(
        title: String,
        details: String,
        action: String,
        onClick: () -> Unit,
    ) {
        Card {
            Column(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(details, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = onClick) { Text(action) }
            }
        }
    }

    @Composable
    private fun StatusMetric(label: String, value: Int, modifier: Modifier = Modifier) {
        Card(modifier = modifier) {
            Column(
                Modifier.fillMaxWidth().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(value.toString(), style = MaterialTheme.typography.titleLarge)
                Text(label, style = MaterialTheme.typography.bodySmall)
            }
        }
    }

    @Composable
    private fun EventRow(
        event: PaymentEvent,
        payload: EventPayload?,
        showRetry: Boolean = true,
        onAuthorizedRetry: () -> Unit,
    ) {
        Card { Column(Modifier.fillMaxWidth().padding(12.dp)) {
            if (payload == null) {
                Text("Payload unavailable; payment details cannot be displayed.")
            } else {
                Text("${payload.currency} ${payload.amount} • ${event.status}")
            }
            val ref = payload?.providerReference.orEmpty()
            Text("Reference: ${if (ref.length > 4) "••••${ref.takeLast(4)}" else "••••"}")
            Text("Received ${DateFormat.getDateTimeInstance().format(Date(event.receivedAtUtc))}")
            event.lastErrorCode?.let { Text("Last error: $it") }
            if (showRetry && event.status == "REVIEW_REQUIRED"
                && event.lastErrorCode?.let { it in RECOVERABLE_REVIEW_CODES } == true) {
                OutlinedButton(onClick = onAuthorizedRetry) { Text("Authorize retry with original evidence") }
            }
        } }
    }

    private fun enqueueSync(heartbeat: Boolean) {
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        if (heartbeat) enqueueHeartbeat()
        val request = OneTimeWorkRequestBuilder<GatewaySyncWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build()
        WorkManager.getInstance(this).enqueueUniqueWork(
            GatewaySyncWorker.UPLOAD_WORK,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            request,
        )
    }

    private fun enqueueHeartbeat() {
        val request = OneTimeWorkRequestBuilder<GatewayHeartbeatWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build()
        WorkManager.getInstance(this).enqueueUniqueWork(
            GatewayHeartbeatWorker.WORK_NAME + "-foreground",
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    private fun isOnline(): Boolean {
        return AppContainer.hasValidatedInternet(this)
    }

    companion object {
        private val RECOVERABLE_REVIEW_CODES = setOf(
            "GATEWAY_SIM_ASSIGNMENT_MISMATCH", "GATEWAY_ASSIGNMENT_VERSION_INVALID",
            "GATEWAY_ASSIGNMENT_TIME_INVALID", "GATEWAY_RECEIVING_ACCOUNT_INACTIVE",
            "GATEWAY_DEVICE_NOT_ACTIVE",
        )
    }
}
