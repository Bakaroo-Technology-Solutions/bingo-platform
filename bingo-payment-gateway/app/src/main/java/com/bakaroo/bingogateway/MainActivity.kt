package com.bakaroo.bingogateway

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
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
    private fun defaultCompanyDeviceName(): String {
        val configuredDeviceName = Settings.Global.getString(
            contentResolver,
            Settings.Global.DEVICE_NAME,
        )?.trim()?.takeIf(String::isNotBlank)
        return configuredDeviceName ?: Build.MODEL.trim().takeIf(String::isNotBlank)
            ?: "Payment Gateway Device"
    }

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
        val defaultDeviceName = remember { defaultCompanyDeviceName() }
        var deviceName by remember {
            mutableStateOf(pendingEnrollment?.displayName ?: defaultDeviceName)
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
        val backendHeartbeatFresh = lastSuccessfulHeartbeat?.let { lastHeartbeat ->
            val age = System.currentTimeMillis() - lastHeartbeat
            age in 0..TimeUnit.MINUTES.toMillis(30)
        } == true

        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            when (destination) {
                                GatewayDestination.STATUS -> "Sunset Payment Gateway • ${GatewayEnvironment.name}"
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
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (destination == GatewayDestination.DEVICE_SETUP) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Company device operations", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "Registration, permissions, and Admin-controlled payment settings.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                item {
                    SectionCard("Device registration") {
                        DetailRow("Environment", GatewayEnvironment.name)
                        DetailRow("Registration", when {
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
                        }
                    }
                }
                if (config != null && config?.environmentConflict != true) {
                    item {
                        SectionCard("Device credentials") {
                            if (config?.configured == true) {
                                Text("Device-bound P-256 signing key")
                                Text("Key ID ${config?.credentialKeyId?.take(12)}…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                OutlinedButton(onClick = { confirmRotateCredential = true }) {
                                    Text(if (pendingRotation == null) "Rotate device credential"
                                        else "Retry pending credential rotation")
                                }
                            }
                            OutlinedButton(onClick = { confirmClearCredentials = true }) {
                                Text("Clear local credentials")
                            }
                            Text(
                                "Clearing local credentials does not revoke the server device; an Admin must revoke it.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                item {
                    SectionCard("SMS permission") {
                        DetailRow("Receive payment SMS", if (smsGranted) "Granted" else "Not granted")
                        if (!smsGranted) {
                            Text(
                                "The gateway needs SMS permission to receive payment messages from Android.",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Button(onClick = { permission.launch(Manifest.permission.RECEIVE_SMS) }) {
                                Text("Grant SMS permission")
                            }
                        }
                    }
                }
                item {
                    SectionCard("Provider SMS configuration") {
                        DetailRow("Status", when {
                            config?.providerConfigurationValid == true -> "Active"
                            (config?.providerConfigurationVersion ?: 0) > 0
                                && config?.providerEnabled == false -> "Disabled by Admin"
                            else -> "Unavailable; sync required"
                        })
                        if ((config?.providerConfigurationVersion ?: 0) > 0) {
                            DetailRow(
                                "Authorized sender IDs",
                                config?.allowedSenderIds?.sorted()?.joinToString().orEmpty(),
                            )
                            DetailRow("Currency", config?.providerCurrency.orEmpty())
                            DetailRow("Timezone", config?.providerTimezone.orEmpty())
                            DetailRow("Parser version", config?.supportedParserVersion.orEmpty())
                        } else {
                            Text(
                                "Provider settings are supplied by Admin and refresh during a signed heartbeat.",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
                if (config?.receivingBankAccountId != null) {
                    item {
                        SectionCard("Receiving account assignment") {
                            DetailRow("Provider and account", "${config?.paymentProvider} • account ID ${config?.receivingBankAccountId}")
                            DetailRow("Assignment version", config?.assignmentVersion.toString())
                            DetailRow(
                                "SIM authorization",
                                config?.authorizedSubscriptionId?.let { "Subscription ID $it" }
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
                                Text(
                                    "Controlled by Admin and refreshed by signed heartbeat.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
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
                    SectionCard("Gateway status") {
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
                                else -> "Ready to receive payment messages"
                            },
                            style = MaterialTheme.typography.titleLarge,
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
                    }
                }
                item {
                    SectionCard("Device readiness") {
                        DetailRow("Registration", when {
                            config?.credentialRevoked == true -> "CREDENTIAL REVOKED"
                            config?.configured == true -> "ENROLLED"
                            pendingEnrollment != null || pendingEnrollmentUnavailable -> "ENROLLMENT INCOMPLETE"
                            else -> "NOT PROVISIONED"
                        })
                        DetailRow("Backend", if (backendHeartbeatFresh) "Reachable" else "Awaiting heartbeat")
                        DetailRow("Internet validation", if (isOnline()) "Validated" else "Not validated")
                        DetailRow("Environment", GatewayEnvironment.name)
                        DetailRow("SMS permission", if (smsGranted) "Granted" else "Not granted")
                        DetailRow(
                            "Provider configuration",
                            if (config?.providerConfigurationValid == true) "Active" else "Unavailable",
                        )
                        DetailRow(
                            "Receiving assignment",
                            if (config?.receivingAssignmentConfigured == true) "Ready" else "Needs Admin",
                        )
                    }
                }
                item {
                    SectionCard("Payment event queue") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatusMetric("Candidates", counts[0], Modifier.weight(1f))
                            StatusMetric(
                                "Review",
                                counts[4],
                                Modifier.weight(1f),
                                if (counts[4] > 0) MaterialTheme.colorScheme.error else SuccessGreen,
                            )
                            StatusMetric("Delivered", counts[6], Modifier.weight(1f), SuccessGreen)
                        }
                        DetailRow("Queued", counts[1].toString())
                        DetailRow("Retrying", counts[2].toString())
                        DetailRow("Temporarily blocked", counts[3].toString())
                        DetailRow("Permanently invalid", counts[5].toString())
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    enqueueSync(heartbeat = true)
                                    message = "Sync and heartbeat queued"
                                },
                            ) { Text("Sync now") }
                            OutlinedButton(
                                modifier = Modifier.weight(1f),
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
                    }
                }
                item {
                    SectionCard("Synchronization history") {
                        DetailRow(
                            "Last successful sync",
                            lastSuccessfulSync?.let { DateFormat.getDateTimeInstance().format(Date(it)) } ?: "Never",
                        )
                        DetailRow(
                            "Last event delivery",
                            lastEventDelivery?.let { DateFormat.getDateTimeInstance().format(Date(it)) } ?: "Never",
                        )
                        DetailRow(
                            "Last heartbeat",
                            lastSuccessfulHeartbeat?.let { DateFormat.getDateTimeInstance().format(Date(it)) }
                                ?: "Never",
                        )
                    }
                }
                item {
                    SectionCard("Diagnostics") {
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
                    }
                }
                    item {
                        SectionCard("Latest activity") {
                            DetailRow("Recent events", "Showing up to 3 of ${counts[0]} local events")
                            TextButton(onClick = { destinationName = GatewayDestination.EVENTS.name }) {
                                Text("View all payment events")
                            }
                        }
                    }
                    if (events.isEmpty()) {
                        item {
                            SectionCard("No recent events") {
                                Text("Payment messages will appear here after the gateway receives them.")
                            }
                        }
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
                }
                if (destination == GatewayDestination.EVENTS) {
                    item {
                        SectionCard("Recent payment events") {
                            DetailRow("Showing", "Latest ${events.size} of ${counts[0]} local events")
                            Text(
                                "References are masked. Delivered means unverified evidence reached the backend; " +
                                    "it does not mean payment settlement.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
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
                            deviceName = defaultDeviceName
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
    private fun SectionCard(
        title: String,
        content: @Composable ColumnScope.() -> Unit,
    ) {
        Card(Modifier.fillMaxWidth()) {
            Column(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                content()
            }
        }
    }

    @Composable
    private fun DetailRow(label: String, value: String) {
        Text(
            text = buildAnnotatedString {
                withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)) {
                    append(label)
                }
                append("  ")
                withStyle(
                    SpanStyle(
                        color = detailValueColor(label, value),
                        fontWeight = FontWeight.SemiBold,
                    ),
                ) {
                    append(value)
                }
            },
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }

    @Composable
    private fun detailValueColor(label: String, value: String): Color {
        val normalized = value.uppercase()
        return when {
            normalized in setOf(
                "ENROLLED", "GRANTED", "ACTIVE", "READY", "CONNECTED", "REACHABLE", "VALIDATED",
            ) -> SuccessGreen
            normalized in setOf("ENROLLMENT INCOMPLETE", "AWAITING HEARTBEAT", "NOT VALIDATED") -> WarningAmber
            normalized.startsWith("DISABLED") || normalized.startsWith("UNAVAILABLE") ||
                normalized == "OFFLINE" || normalized == "NOT GRANTED" ||
                normalized == "NOT PROVISIONED" || normalized == "NEEDS ADMIN" ||
                normalized.contains("REVOKED") || normalized.contains("CONFLICT") ||
                normalized.contains("RECOVERY") || normalized.contains("NO UNAMBIGUOUS") ->
                MaterialTheme.colorScheme.error
            (label == "Queued" || label == "Retrying") && value.toIntOrNull()?.let { it > 0 } == true ->
                WarningAmber
            (label == "Temporarily blocked" || label == "Permanently invalid") &&
                value.toIntOrNull()?.let { it > 0 } == true -> MaterialTheme.colorScheme.error
            label == "Last successful sync" && normalized == "NEVER" -> WarningAmber
            else -> MaterialTheme.colorScheme.onSurface
        }
    }

    @Composable
    private fun StatusMetric(
        label: String,
        value: Int,
        modifier: Modifier = Modifier,
        valueColor: Color = MaterialTheme.colorScheme.onSurface,
    ) {
        Card(modifier = modifier) {
            Column(
                Modifier.fillMaxWidth().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(value.toString(), style = MaterialTheme.typography.titleLarge, color = valueColor)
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
        private val SuccessGreen = Color(0xFF1B5E20)
        private val WarningAmber = Color(0xFF8A5A00)
        private val RECOVERABLE_REVIEW_CODES = setOf(
            "GATEWAY_SIM_ASSIGNMENT_MISMATCH", "GATEWAY_ASSIGNMENT_VERSION_INVALID",
            "GATEWAY_ASSIGNMENT_TIME_INVALID", "GATEWAY_RECEIVING_ACCOUNT_INACTIVE",
            "GATEWAY_DEVICE_NOT_ACTIVE",
        )
    }
}
