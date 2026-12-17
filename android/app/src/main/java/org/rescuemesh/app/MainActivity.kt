package org.rescuemesh.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlin.random.Random
import org.rescuemesh.sdk.NearbyMeshTransport
import org.rescuemesh.sdk.NearbyPermissions
import org.rescuemesh.sdk.TRANSPORT_DEMO_SERVICE_ID
import org.rescuemesh.sdk.protocol.MeshEnvelopeCodec

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: RescueViewModel = viewModel(factory = RescueViewModelFactory)
            val mesh: MeshSessionViewModel = viewModel(factory = MeshSessionViewModelFactory)
            val enrollment: EnrollmentViewModel = viewModel(factory = EnrollmentViewModelFactory)
            val incident: OriginStatusViewModel = viewModel(factory = OriginStatusViewModelFactory)
            val stagingUpload: StagingUploadViewModel = viewModel(factory = StagingUploadViewModelFactory)
            val state by viewModel.state.collectAsStateWithLifecycle()
            val uploadState by stagingUpload.state.collectAsStateWithLifecycle()
            LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
                viewModel.stopLocationSearch()
                mesh.stop()
            }
            val locationPermission = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions(),
            ) {
                if (hasPreciseLocation()) viewModel.captureLocation()
                else viewModel.locationPermissionUnavailable()
            }
            val nearbyPermission = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions(),
            ) {
                if (NearbyPermissions.missing(this).isEmpty()) mesh.start()
                else mesh.permissionDenied()
            }
            val dark = isSystemInDarkTheme()
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = !dark
            }
            RescueMeshTheme(dark = dark) {
                RescueScreen(
                    state = state,
                    onTab = viewModel::selectTab,
                    onCategory = viewModel::selectCategory,
                    onNote = viewModel::editNote,
                    onReview = viewModel::review,
                    onReviewMobileDrill = viewModel::reviewMobileDrill,
                    onDismissReview = viewModel::dismissReview,
                    onSave = viewModel::saveTestRequest,
                    onRetryHistory = viewModel::reloadHistory,
                    onAttachLocation = {
                        if (hasPreciseLocation()) viewModel.captureLocation()
                        else locationPermission.launch(arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION,
                        ))
                    },
                    onRemoveLocation = viewModel::removeLocation,
                    onOpenLocationPermissions = ::openAppPermissions,
                    onOpenDeviceLocation = { startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) },
                    stagingUpload = uploadState,
                    onStagingUpload = stagingUpload::send,
                    meshContent = {
                        val transportState by mesh.state.collectAsStateWithLifecycle()
                        val feedback by mesh.feedback.collectAsStateWithLifecycle()
                        val delivery by mesh.delivery.collectAsStateWithLifecycle()
                        val receipt by mesh.receipt.collectAsStateWithLifecycle()
                        MeshScreen(
                            state = transportState,
                            displayName = mesh.displayName,
                            feedback = feedback,
                            delivery = delivery,
                            receipt = receipt,
                            onSendDemo = mesh::sendDemo,
                            onRetryDemo = mesh::retryDemo,
                            onStart = {
                                val missing = NearbyPermissions.missing(this)
                                if (missing.isEmpty()) mesh.start()
                                else {
                                    val location = listOf(
                                        Manifest.permission.ACCESS_COARSE_LOCATION,
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                    )
                                    val request = if (missing.any { it in location }) (missing + location).distinct()
                                    else missing
                                    nearbyPermission.launch(request.toTypedArray())
                                }
                            },
                            onStop = mesh::stop,
                            onOpenPermissions = ::openAppPermissions,
                            onConnect = mesh::connect,
                            onConfirm = mesh::confirm,
                            onDisconnect = mesh::disconnect,
                            enrollmentContent = {
                                val status by enrollment.status.collectAsStateWithLifecycle()
                                EnrollmentPanel(
                                    status, enrollment::enrollAutomatically,
                                    canReset = resources.getBoolean(R.bool.allow_enrollment_reset) && enrollment.canReset(),
                                    onReset = {
                                        enrollment.reset(
                                            prepare = {
                                                mesh.prepareEnrollmentReset()
                                                incident.clear()
                                            },
                                            finish = mesh::finishEnrollmentReset,
                                        )
                                    },
                                )
                                if (status is EnrollmentStatus.Enrolled) {
                                    val preparation by mesh.relayPreparation.collectAsStateWithLifecycle()
                                    val received by mesh.relayInboxSize.collectAsStateWithLifecycle()
                                    val accepted by mesh.acceptedRelayCount.collectAsStateWithLifecycle()
                                    RelayStatusPanel(preparation, received, accepted, mesh::prepareRelay)
                                }
                            },
                            incidentContent = {
                                val registration by enrollment.status.collectAsStateWithLifecycle()
                                if (registration is EnrollmentStatus.Enrolled) {
                                    val incidentState by incident.state.collectAsStateWithLifecycle()
                                    OriginStatusPanel(incidentState, incident::refresh)
                                }
                            },
                        )
                    },
                )
            }
        }
    }

    private fun hasPreciseLocation(): Boolean =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun openAppPermissions() {
        startActivity(Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null),
        ))
    }
}

private val MeshSessionViewModelFactory = viewModelFactory {
    initializer {
        val app = checkNotNull(this[APPLICATION_KEY]) as RescueMeshApplication
        val transport = NearbyMeshTransport(app, TRANSPORT_DEMO_SERVICE_ID, MeshEnvelopeCodec.MAX_FRAME_BYTES)
        MeshSessionViewModel(
            transport,
            app.getString(R.string.mesh_device_alias, Random.nextInt(1000, 10000)),
            relay = QueuedSosRelay(transport, app.enrollment, app.sosRepository),
            sentDrillStore = app.sosRepository,
            receivedStore = app.sosRepository,
        )
    }
}

private val RescueViewModelFactory = viewModelFactory {
    initializer {
        val app = checkNotNull(this[APPLICATION_KEY]) as RescueMeshApplication
        RescueViewModel(createSavedStateHandle(), app.sosRepository, app.sosLocationSource)
    }
}

private val EnrollmentViewModelFactory = viewModelFactory {
    initializer {
        val app = checkNotNull(this[APPLICATION_KEY]) as RescueMeshApplication
        EnrollmentViewModel(app.enrollment, app.getString(R.string.default_staging_url))
    }
}

private val OriginStatusViewModelFactory = viewModelFactory {
    initializer {
        val app = checkNotNull(this[APPLICATION_KEY]) as RescueMeshApplication
        OriginStatusViewModel(app.enrollment::fetchIncidentStatus)
    }
}

private val StagingUploadViewModelFactory = viewModelFactory {
    initializer {
        val app = checkNotNull(this[APPLICATION_KEY]) as RescueMeshApplication
        StagingUploadViewModel(app.stagingUploader::uploadPending)
    }
}
