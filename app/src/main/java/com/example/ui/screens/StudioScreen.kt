package com.example.ui.screens

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.components.MarkdownRichText
import com.example.ui.components.PrecisionCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.bringIntoViewOnFocus
import com.example.ui.components.copyToClipboard
import com.example.ui.theme.CoralDarkBg
import com.example.ui.theme.CoralError
import com.example.ui.theme.IndigoDarkBg
import com.example.ui.theme.IndigoThinking
import com.example.viewmodel.MindSparqViewModel
import java.util.Locale

@Composable
fun StudioScreen(viewModel: MindSparqViewModel) {
    val context = LocalContext.current
    val studioState by viewModel.studioState.collectAsStateWithLifecycle()

    var activeTab by remember { mutableIntStateOf(0) }
    var useHighThinking by remember { mutableStateOf(true) }

    // Coding Studio state
    var selectedLang by remember { mutableStateOf("Kotlin") }
    var codingTask by remember { mutableStateOf("Generate") }
    var codingInput by remember { mutableStateOf("") }

    // Document Studio state
    var docQuestion by remember { mutableStateOf("") }
    var docSavedNotice by remember { mutableStateOf(false) }

    // Vision Studio state
    var visionBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var visionPrompt by remember { mutableStateOf("Analyze this image in technical detail and extract key facts.") }

    // Audio Studio state
    var transcriptText by remember { mutableStateOf("") }
    var voiceNotice by remember { mutableStateOf<String?>(null) }

    var ttsReady by remember { mutableStateOf(false) }
    val tts = remember {
        var engine: TextToSpeech? = null
        engine = TextToSpeech(context) { code ->
            if (code == TextToSpeech.SUCCESS) {
                engine?.language = Locale.US
                ttsReady = true
            }
        }
        engine
    }
    DisposableEffect(Unit) {
        onDispose {
            tts.stop()
            tts.shutdown()
        }
    }

    val docPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            docSavedNotice = false
            viewModel.loadStudioDocument(uri)
        }
    }

    val visionPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val raw = BitmapFactory.decodeStream(stream)
                    if (raw != null) {
                        val maxDim = 1280
                        visionBitmap = if (raw.width > maxDim || raw.height > maxDim) {
                            val ratio = maxDim.toFloat() / maxOf(raw.width, raw.height).toFloat()
                            Bitmap.createScaledBitmap(raw, (raw.width * ratio).toInt().coerceAtLeast(1), (raw.height * ratio).toInt().coerceAtLeast(1), true)
                        } else raw
                    }
                }
            }
        }
    }

    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = matches?.firstOrNull().orEmpty()
            if (spoken.isNotBlank()) {
                transcriptText = if (transcriptText.isBlank()) spoken else "$transcriptText\n$spoken"
                voiceNotice = "Captured speech transcript."
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = activeTab) {
            Tab(selected = activeTab == 0, onClick = { activeTab = 0 }, text = { Text("Coding") }, modifier = Modifier.testTag("studio_tab_coding"))
            Tab(selected = activeTab == 1, onClick = { activeTab = 1 }, text = { Text("Docs") }, modifier = Modifier.testTag("studio_tab_docs"))
            Tab(selected = activeTab == 2, onClick = { activeTab = 2 }, text = { Text("Vision") }, modifier = Modifier.testTag("studio_tab_vision"))
            Tab(selected = activeTab == 3, onClick = { activeTab = 3 }, text = { Text("Audio") }, modifier = Modifier.testTag("studio_tab_audio"))
        }

        if (!studioState.errorMessage.isNullOrBlank()) {
            Surface(color = CoralDarkBg, contentColor = CoralError, modifier = Modifier.fillMaxWidth()) {
                Text(studioState.errorMessage!!, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 56.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(
                        selected = useHighThinking,
                        onClick = { useHighThinking = !useHighThinking },
                        label = { Text(if (useHighThinking) "Gemini 4 Hydrogen · Deep Reasoning" else "Gemini 4 Hydrogen · Fast") },
                        leadingIcon = { Icon(Icons.Outlined.Psychology, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = IndigoDarkBg,
                            selectedLabelColor = IndigoThinking,
                            selectedLeadingIconColor = IndigoThinking,
                        ),
                    )
                    if (studioState.isRunning) {
                        OutlinedButton(onClick = { viewModel.cancelStudioTask() }) {
                            Icon(Icons.Outlined.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Stop")
                        }
                    }
                }
            }

            when (activeTab) {
                0 -> {
                    item {
                        PrecisionCard {
                            SectionHeader(
                                title = "Coding Studio",
                                subtitle = "Architecture, debugging, refactoring & unit tests"
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(listOf("Kotlin", "Python", "TypeScript", "Rust", "C++ / JNI", "SQL")) { lang ->
                                    FilterChip(selected = selectedLang == lang, onClick = { selectedLang = lang }, label = { Text(lang) })
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(listOf("Generate", "Debug", "Refactor", "Unit Tests", "Architecture")) { mode ->
                                    FilterChip(selected = codingTask == mode, onClick = { codingTask = mode }, label = { Text(mode) })
                                }
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            OutlinedTextField(
                                value = codingInput,
                                onValueChange = { codingInput = it },
                                label = { Text("Describe task or paste $selectedLang snippet") },
                                minLines = 4,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .bringIntoViewOnFocus()
                                    .testTag("studio_coding_input"),
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Button(
                                onClick = {
                                    viewModel.runStudioPrompt(
                                        taskLabel = "$codingTask · $selectedLang",
                                        systemInstruction = "You are MindSparQ Principal Software Engineer specializing in $selectedLang. Return clean, compilable code with concise technical notes.",
                                        prompt = "Task: $codingTask in $selectedLang.\n\n$codingInput",
                                        useHighThinking = useHighThinking,
                                    )
                                },
                                enabled = codingInput.isNotBlank() && !studioState.isRunning,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("studio_coding_run_btn"),
                            ) {
                                Icon(Icons.Outlined.Code, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Run $codingTask")
                            }
                        }
                    }
                }

                1 -> {
                    item {
                        PrecisionCard {
                            SectionHeader(
                                title = "Document & RAG Studio",
                                subtitle = "Import local text/Markdown/JSON/code via SAF & index into Memory"
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { docPicker.launch(arrayOf("text/*", "application/json", "application/xml")) },
                                    modifier = Modifier.testTag("studio_doc_pick_btn"),
                                ) {
                                    Icon(Icons.Outlined.Description, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Import File")
                                }
                                if (studioState.loadedDocumentName != null) {
                                    FilledTonalButton(
                                        onClick = {
                                            viewModel.saveStudioDocumentToMemory()
                                            docSavedNotice = true
                                        }
                                    ) {
                                        Icon(Icons.Outlined.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(if (docSavedNotice) "Saved to RAG" else "Save to Memory")
                                    }
                                }
                            }
                            if (studioState.loadedDocumentName != null) {
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = "Loaded: ${studioState.loadedDocumentName} (${studioState.loadedDocumentText.length} chars)",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = docQuestion,
                                    onValueChange = { docQuestion = it },
                                    label = { Text("Ask a question or leave blank to summarize") },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .bringIntoViewOnFocus(),
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = {
                                            val q = docQuestion.ifBlank { "Provide an executive summary, key facts, and action items." }
                                            viewModel.runStudioPrompt(
                                                taskLabel = "Doc Analysis",
                                                systemInstruction = "Answer strictly based on the supplied local document content.",
                                                prompt = "Document (${studioState.loadedDocumentName}):\n${studioState.loadedDocumentText.take(28_000)}\n\nRequest: $q",
                                                useHighThinking = useHighThinking,
                                            )
                                        },
                                        enabled = !studioState.isRunning,
                                    ) { Text("Analyze") }
                                    OutlinedButton(
                                        onClick = {
                                            viewModel.runStudioPrompt(
                                                taskLabel = "Nepali Translation",
                                                systemInstruction = "Translate accurately into clear Nepali while keeping technical terms precise.",
                                                prompt = "Translate the key summary of this document into Nepali:\n\n${studioState.loadedDocumentText.take(12_000)}",
                                                useHighThinking = false,
                                            )
                                        },
                                        enabled = !studioState.isRunning,
                                    ) { Text("Translate (Nepali)") }
                                }
                            }
                        }
                    }
                }

                2 -> {
                    item {
                        PrecisionCard {
                            SectionHeader(
                                title = "Vision Studio",
                                subtitle = "Zero-permission Photo Picker + Gemini Multimodal Understanding"
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Button(
                                onClick = {
                                    visionPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                                modifier = Modifier.testTag("studio_vision_pick_btn"),
                            ) {
                                Icon(Icons.Outlined.Image, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Select Photo / Screenshot")
                            }
                            if (visionBitmap != null) {
                                Spacer(modifier = Modifier.height(12.dp))
                                Image(
                                    bitmap = visionBitmap!!.asImageBitmap(),
                                    contentDescription = "Selected vision input",
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(210.dp)
                                        .clip(RoundedCornerShape(12.dp)),
                                    contentScale = ContentScale.Crop,
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                OutlinedTextField(
                                    value = visionPrompt,
                                    onValueChange = { visionPrompt = it },
                                    label = { Text("Vision Analysis Prompt") },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .bringIntoViewOnFocus(),
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Button(
                                    onClick = {
                                        viewModel.runStudioPrompt(
                                            taskLabel = "Vision Analysis",
                                            systemInstruction = "You are MindSparQ Vision Analyst. Describe exact visible details, OCR text accurately, and never fabricate unseen content.",
                                            prompt = visionPrompt,
                                            useHighThinking = useHighThinking,
                                            imageBitmap = visionBitmap,
                                        )
                                    },
                                    enabled = !studioState.isRunning,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Icon(Icons.Outlined.PlayArrow, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Analyze Image")
                                }
                            }
                        }
                    }
                }

                3 -> {
                    item {
                        PrecisionCard {
                            SectionHeader(
                                title = "Audio & Voice Studio",
                                subtitle = "Android Speech Input, Local Text-to-Speech & Transcript AI"
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak note or command for MindSparQ")
                                        }
                                        runCatching { speechLauncher.launch(intent) }.onFailure {
                                            voiceNotice = "No speech recognizer app available on this device."
                                        }
                                    },
                                    modifier = Modifier.testTag("studio_audio_mic_btn"),
                                ) {
                                    Icon(Icons.Outlined.Mic, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Dictate")
                                }
                                FilledTonalButton(
                                    onClick = {
                                        if (ttsReady && transcriptText.isNotBlank()) {
                                            tts.speak(transcriptText.take(2000), TextToSpeech.QUEUE_FLUSH, null, "studio_tts")
                                        }
                                    },
                                    enabled = ttsReady && transcriptText.isNotBlank(),
                                ) {
                                    Icon(Icons.Outlined.VolumeUp, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Speak")
                                }
                            }
                            if (!voiceNotice.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(voiceNotice!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            OutlinedTextField(
                                value = transcriptText,
                                onValueChange = { transcriptText = it },
                                label = { Text("Transcript or text to synthesize / summarize") },
                                minLines = 4,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .bringIntoViewOnFocus(),
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Button(
                                onClick = {
                                    viewModel.runStudioPrompt(
                                        taskLabel = "Transcript Summary",
                                        systemInstruction = "Summarize voice transcripts into clean bullet points and next actions.",
                                        prompt = "Clean up and summarize this voice transcript:\n\n$transcriptText",
                                        useHighThinking = false,
                                    )
                                },
                                enabled = transcriptText.isNotBlank() && !studioState.isRunning,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Summarize Transcript with Gemini")
                            }
                        }
                    }
                }
            }

            // Streaming / Final Output Card
            if (studioState.isRunning || studioState.output.isNotBlank()) {
                item {
                    PrecisionCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (studioState.isRunning) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                }
                                Text(
                                    text = studioState.activeTaskLabel.ifBlank { "Studio Output" },
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            if (studioState.output.isNotBlank()) {
                                IconButton(onClick = { copyToClipboard(context, "Studio Output", studioState.output) }) {
                                    Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy studio output")
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        if (studioState.output.isBlank() && studioState.isRunning) {
                            Text(
                                "Processing with ${if (useHighThinking) "Gemini 4 Hydrogen (Deep Reasoning)" else "Gemini 4 Hydrogen"}...",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            MarkdownRichText(markdown = studioState.output)
                        }
                    }
                }
            }
        }
    }
}
