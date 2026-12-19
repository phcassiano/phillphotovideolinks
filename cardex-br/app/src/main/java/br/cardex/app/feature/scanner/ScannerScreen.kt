package br.cardex.app.feature.scanner

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.cardex.app.core.ui.appViewModel
import br.cardex.app.core.ui.theme.MonoLabel
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private const val HOLD_MS = 1800

@Composable
fun ScannerScreen(onBack: () -> Unit, onResult: () -> Unit, onOpenSettings: () -> Unit) {
    val vm = appViewModel { ScannerViewModel(it.scanPipeline, it.scanSessions, it.settings) }
    val state by vm.state.collectAsStateWithLifecycle()
    val isMock by vm.isMockMode.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var hasPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var askedOnce by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        hasPermission = it
        askedOnce = true
    }

    LaunchedEffect(state) {
        if (state == ScanUiState.Done) {
            vm.consumeDone()
            onResult()
        }
    }
    BackHandler(enabled = vm.isBusy) { vm.cancel() }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (hasPermission) {
            CameraContent(vm, state)
        } else {
            PermissionRequest(
                permanentlyDenied = askedOnce,
                onRequest = { launcher.launch(Manifest.permission.CAMERA) },
                onOpenAppSettings = {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                    )
                },
            )
        }

        // Barra superior
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { if (vm.isBusy) vm.cancel(); onBack() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar", tint = Color.White)
            }
            Spacer(Modifier.weight(1f))
            Surface(
                shape = RoundedCornerShape(50),
                color = Color.Black.copy(alpha = 0.55f),
                onClick = onOpenSettings,
            ) {
                Text(
                    if (isMock) "MODO SIMULADO" else "RECONHECIMENTO NA NUVEM",
                    style = MonoLabel, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }

    when (val s = state) {
        is ScanUiState.QualityProblem -> AlertDialog(
            onDismissRequest = vm::reset,
            icon = { Icon(Icons.Outlined.WarningAmber, null) },
            title = { Text("Imagem com pouca qualidade") },
            text = { Text("${s.issue.message} Para um resultado melhor, tente de novo com mais luz e o celular firme.") },
            confirmButton = { Button(onClick = vm::reset) { Text("Tentar de novo") } },
            dismissButton = { TextButton(onClick = vm::continueAnyway) { Text("Analisar mesmo assim") } },
        )
        is ScanUiState.Failed -> AlertDialog(
            onDismissRequest = vm::reset,
            title = { Text("Algo deu errado") },
            text = { Text(s.message) },
            confirmButton = { Button(onClick = vm::reset) { Text("Ok") } },
        )
        else -> Unit
    }
}

@Composable
private fun CameraContent(vm: ScannerViewModel, state: ScanUiState) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val progress = remember { Animatable(0f) }
    var hint by remember { mutableStateOf("Enquadre o carro e segure o botão") }

    val controller = remember {
        LifecycleCameraController(context).apply {
            setEnabledUseCases(CameraController.IMAGE_CAPTURE)
            imageCaptureMode = ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
        }
    }
    DisposableEffect(lifecycleOwner) {
        controller.bindToLifecycle(lifecycleOwner)
        onDispose { controller.unbind() }
    }

    fun capture() {
        val file = vm.newCaptureFile()
        controller.takePicture(
            ImageCapture.OutputFileOptions.Builder(file).build(),
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) = vm.onCaptured(file)
                override fun onError(exception: ImageCaptureException) = vm.onCaptureFailed()
            },
        )
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(
            factory = { ctx ->
                PreviewView(ctx).apply {
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                    this.controller = controller
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        Viewfinder(Modifier.align(Alignment.Center).fillMaxWidth(0.86f).aspectRatio(1.5f))

        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                "Não use dirigindo. Escaneie parado e em local seguro.",
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
            Text(hint, color = Color.White, style = MaterialTheme.typography.bodyMedium)

            var holdJob by remember { mutableStateOf<Job?>(null) }
            val ringColor = MaterialTheme.colorScheme.primary
            Box(
                Modifier.size(96.dp)
                    .semantics { contentDescription = "Segure para escanear" }
                    .pointerInput(state) {
                        if (state != ScanUiState.Idle) return@pointerInput
                        detectTapGestures(onPress = {
                            hint = "Segure firme…"
                            holdJob = scope.launch {
                                progress.snapTo(0f)
                                progress.animateTo(1f, tween(HOLD_MS, easing = LinearEasing))
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                hint = "Capturando…"
                                capture()
                            }
                            tryAwaitRelease()
                            if (progress.value < 1f) {
                                holdJob?.cancel()
                                scope.launch { progress.animateTo(0f, tween(200)) }
                                hint = "Segure até completar o círculo"
                            }
                        })
                    },
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    drawCircle(Color.White.copy(alpha = 0.25f), style = Stroke(8.dp.toPx()))
                    drawArc(
                        ringColor, startAngle = -90f, sweepAngle = 360f * progress.value, useCenter = false,
                        style = Stroke(8.dp.toPx(), cap = StrokeCap.Round),
                    )
                }
                Box(
                    Modifier.size(70.dp).clip(CircleShape).background(ringColor),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.CenterFocusStrong, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(34.dp)) }
            }
        }

        val busyText = when (state) {
            ScanUiState.Capturing -> "Capturando a foto…"
            ScanUiState.Protecting -> "Protegendo a privacidade…\nBorrando placas e rostos no seu celular"
            ScanUiState.Recognizing -> "Identificando o veículo…"
            else -> null
        }
        if (busyText != null) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.72f)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    CircularProgressIndicator()
                    Text(busyText, color = Color.White, textAlign = TextAlign.Center)
                    OutlinedButton(onClick = {
                        vm.cancel()
                        scope.launch { progress.snapTo(0f) }
                        hint = "Scan cancelado. Enquadre e segure de novo."
                    }) { Text("Cancelar") }
                }
            }
        }
        LaunchedEffect(state) {
            if (state == ScanUiState.Idle && progress.value >= 1f) {
                progress.snapTo(0f)
                hint = "Enquadre o carro e segure o botão"
            }
        }
    }
}

@Composable
private fun Viewfinder(modifier: Modifier) {
    val color = MaterialTheme.colorScheme.primary
    Canvas(modifier) {
        val len = size.minDimension * 0.16f
        val w = 4.dp.toPx()
        val corners = listOf(
            Offset(0f, 0f) to Pair(Offset(len, 0f), Offset(0f, len)),
            Offset(size.width, 0f) to Pair(Offset(size.width - len, 0f), Offset(size.width, len)),
            Offset(0f, size.height) to Pair(Offset(len, size.height), Offset(0f, size.height - len)),
            Offset(size.width, size.height) to Pair(Offset(size.width - len, size.height), Offset(size.width, size.height - len)),
        )
        corners.forEach { (c, ends) ->
            drawLine(color, c, ends.first, w, StrokeCap.Round)
            drawLine(color, c, ends.second, w, StrokeCap.Round)
        }
    }
}

@Composable
private fun PermissionRequest(permanentlyDenied: Boolean, onRequest: () -> Unit, onOpenAppSettings: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Outlined.CameraAlt, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(56.dp))
        Spacer(Modifier.height(16.dp))
        Text("Precisamos da câmera", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(
            "A câmera é usada só enquanto você escaneia. A foto é tratada no celular: placas e rostos são borrados e os " +
                "metadados (como localização) são removidos.",
            textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = onRequest) { Text("Permitir câmera") }
        if (permanentlyDenied) {
            TextButton(onClick = onOpenAppSettings) { Text("Abrir configurações do Android") }
        }
    }
}
