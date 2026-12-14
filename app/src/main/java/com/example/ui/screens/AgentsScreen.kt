package com.example.ui.screens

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.GppGood
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.agents.HarnessPattern
import com.example.ui.components.MarkdownRichText
import com.example.ui.components.PrecisionCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.bringIntoViewOnFocus
import com.example.ui.theme.CoralDarkBg
import com.example.ui.theme.CoralError
import com.example.ui.theme.EmeraldDarkBg
import com.example.ui.theme.EmeraldOnline
import com.example.ui.theme.IndigoDarkBg
import com.example.ui.theme.IndigoThinking
import com.example.viewmodel.AgentServerViewModel

@Composable
fun AgentsScreen(viewModel: AgentServerViewModel) {
    val agents by viewModel.agents.collectAsStateWithLifecycle()
    val activeWorkflow by viewModel.activeWorkflow.collectAsStateWithLifecycle()
    val selectedPattern by viewModel.selectedHarnessPattern.collectAsStateWithLifecycle()
    val workflowRuns by viewModel.workflowRuns.collectAsStateWithLifecycle()
    val memories by viewModel.memories.collectAsStateWithLifecycle()
    val mcpServers by viewModel.mcpServers.collectAsStateWithLifecycle()
    val skills by viewModel.skills.collectAsStateWithLifecycle()

    val enabledSkillsCount = remember(skills) { skills.count { it.enabled } }

    var selectedTab by remember { mutableIntStateOf(0) }
    var selectedAgentId by remember { mutableStateOf("agent_karpathy_coder") }
    var objectiveInput by remember { mutableStateOf("") }

    var memTitle by remember { mutableStateOf("") }
    var memContent by remember { mutableStateOf("") }
    var memType by remember { mutableStateOf("PROJECT") }
    var memTags by remember { mutableStateOf("android,architecture") }

    Column(modifier = Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = selectedTab) {
            Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("AI Harness") }, modifier = Modifier.testTag("agents_tab_dag"))
            Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Memory (${memories.size})") }, modifier = Modifier.testTag("agents_tab_memory"))
            Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("MCP & Skills ($enabledSkillsCount)") }, modifier = Modifier.testTag("agents_tab_mcp"))
        }

        when (selectedTab) {
            0 -> {
                val chosenAgent = agents.firstOrNull { it.id == selectedAgentId } ?: agents.firstOrNull()
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 56.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    item {
                        PrecisionCard {
                            SectionHeader(
                                title = "Agentic AI Harness",
                                subtitle = "Anthropic patterns · Karpathy discipline · Live Pro Skills & MCP"
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "Harness Execution Pattern:",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(HarnessPattern.entries) { pattern ->
                                    FilterChip(
                                        selected = selectedPattern == pattern,
                                        onClick = { viewModel.selectHarnessPattern(pattern) },
                                        label = { Text(pattern.displayName) },
                                        modifier = Modifier.testTag("harness_pattern_${pattern.name}"),
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = selectedPattern.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )

                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "Specialist Agent:",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(agents, key = { it.id }) { agent ->
                                    FilterChip(
                                        selected = agent.id == chosenAgent?.id,
                                        onClick = { selectedAgentId = agent.id },
                                        label = { Text(agent.name) },
                                    )
                                }
                            }
                            if (chosenAgent != null) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(chosenAgent.objective, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    StatusPill(
                                        text = chosenAgent.roleTag,
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                    StatusPill(
                                        text = if (chosenAgent.requireApproval) "Approval Gate: ON" else "Auto-Execute",
                                        containerColor = IndigoDarkBg,
                                        contentColor = IndigoThinking,
                                        icon = Icons.Outlined.GppGood,
                                    )
                                    StatusPill(
                                        text = "$enabledSkillsCount Skills ON",
                                        containerColor = EmeraldDarkBg,
                                        contentColor = EmeraldOnline,
                                        icon = Icons.Outlined.Extension,
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        "Scope: ${chosenAgent.permissionScope}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    OutlinedButton(
                                        onClick = { selectedTab = 2 },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    ) {
                                        Text("Configure Skills", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))
                            OutlinedTextField(
                                value = objectiveInput,
                                onValueChange = { objectiveInput = it },
                                label = { Text("Define app dev, UX/UI, MCP, or security objective") },
                                minLines = 3,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .bringIntoViewOnFocus()
                                    .testTag("agent_objective_input"),
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Button(
                                onClick = {
                                    if (chosenAgent != null) {
                                        viewModel.startGraphWorkflow(chosenAgent, objectiveInput)
                                    }
                                },
                                enabled = chosenAgent != null && objectiveInput.isNotBlank() && activeWorkflow.overallState != "RUNNING",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("agent_launch_dag_btn"),
                            ) {
                                Icon(Icons.Outlined.AccountTree, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Launch ${selectedPattern.shortBadge} Workflow")
                            }
                        }
                    }

                    // Active DAG Execution View
                    if (activeWorkflow.steps.isNotEmpty()) {
                        item {
                            PrecisionCard {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text("Active Run · ${activeWorkflow.agentName}", style = MaterialTheme.typography.titleMedium)
                                    StatusPill(
                                        text = activeWorkflow.overallState,
                                        containerColor = when (activeWorkflow.overallState) {
                                            "COMPLETED" -> EmeraldDarkBg
                                            "WAITING_FOR_APPROVAL" -> IndigoDarkBg
                                            "FAILED", "CANCELLED" -> CoralDarkBg
                                            else -> MaterialTheme.colorScheme.primaryContainer
                                        },
                                        contentColor = when (activeWorkflow.overallState) {
                                            "COMPLETED" -> EmeraldOnline
                                            "WAITING_FOR_APPROVAL" -> IndigoThinking
                                            "FAILED", "CANCELLED" -> CoralError
                                            else -> MaterialTheme.colorScheme.onPrimaryContainer
                                        }
                                    )
                                }

                                if (!activeWorkflow.errorMessage.isNullOrBlank()) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(activeWorkflow.errorMessage!!, style = MaterialTheme.typography.bodySmall, color = CoralError)
                                }

                                Spacer(modifier = Modifier.height(12.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    activeWorkflow.steps.forEach { step ->
                                        Surface(
                                            color = MaterialTheme.colorScheme.surfaceContainer,
                                            shape = MaterialTheme.shapes.small,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Column(modifier = Modifier.padding(12.dp)) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Text(step.title, style = MaterialTheme.typography.titleSmall)
                                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                        if (step.status == "RUNNING") {
                                                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                                        } else if (step.status == "COMPLETED") {
                                                            Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = EmeraldOnline, modifier = Modifier.size(16.dp))
                                                        }
                                                        Text(
                                                            step.status,
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = if (step.status == "COMPLETED") EmeraldOnline else MaterialTheme.colorScheme.primary,
                                                        )
                                                    }
                                                }
                                                if (step.output.isNotBlank()) {
                                                    Spacer(modifier = Modifier.height(6.dp))
                                                    MarkdownRichText(markdown = step.output)
                                                }
                                            }
                                        }
                                    }
                                }

                                // Human Approval Checkpoint Buttons
                                if (activeWorkflow.overallState == "WAITING_FOR_APPROVAL") {
                                    Spacer(modifier = Modifier.height(14.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Button(
                                            onClick = { viewModel.approveWorkflowAndContinue() },
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("workflow_approve_btn"),
                                        ) {
                                            Icon(Icons.Outlined.PlayArrow, contentDescription = null)
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Approve & Execute")
                                        }
                                        OutlinedButton(
                                            onClick = { viewModel.rejectWorkflow() },
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = CoralError),
                                            modifier = Modifier.testTag("workflow_reject_btn"),
                                        ) {
                                            Text("Reject")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (workflowRuns.isNotEmpty()) {
                        item { SectionHeader(title = "Checkpoint History", subtitle = "${workflowRuns.size} persisted runs") }
                        items(workflowRuns.take(8), key = { it.id }) { run ->
                            PrecisionCard {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(run.workflowName, style = MaterialTheme.typography.titleSmall)
                                        Text(run.objective, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    StatusPill(
                                        text = run.state,
                                        containerColor = if (run.state == "COMPLETED") EmeraldDarkBg else MaterialTheme.colorScheme.surfaceContainer,
                                        contentColor = if (run.state == "COMPLETED") EmeraldOnline else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            1 -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 56.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item {
                        PrecisionCard {
                            SectionHeader(
                                title = "Context & Project Memory",
                                subtitle = "Automatically retrieved & token-budgeted into Chat and Agents"
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(listOf("PROJECT", "LONG_TERM", "DOCUMENT_RAG")) { t ->
                                    FilterChip(selected = memType == t, onClick = { memType = t }, label = { Text(t) })
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedTextField(
                                value = memTitle,
                                onValueChange = { memTitle = it },
                                label = { Text("Memory Title") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .bringIntoViewOnFocus(),
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedTextField(
                                value = memContent,
                                onValueChange = { memContent = it },
                                label = { Text("Verified project fact, spec, or preference") },
                                minLines = 3,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .bringIntoViewOnFocus(),
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedTextField(
                                value = memTags,
                                onValueChange = { memTags = it },
                                label = { Text("Comma-separated retrieval tags") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .bringIntoViewOnFocus(),
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Button(
                                onClick = {
                                    viewModel.addMemory(memTitle, memContent, memType, memTags)
                                    memTitle = ""
                                    memContent = ""
                                },
                                enabled = memTitle.isNotBlank() && memContent.isNotBlank(),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Outlined.Add, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Store in Local Memory DB")
                            }
                        }
                    }

                    items(memories, key = { it.id }) { item ->
                        PrecisionCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.title, style = MaterialTheme.typography.titleMedium)
                                    Text("${item.memoryType} · ${item.source}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                }
                                Row {
                                    IconButton(onClick = { viewModel.toggleMemoryPin(item) }) {
                                        Icon(
                                            Icons.Outlined.PushPin,
                                            contentDescription = "Pin memory",
                                            tint = if (item.pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    IconButton(onClick = { viewModel.deleteMemory(item.id) }) {
                                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete memory")
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(item.content, style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }

            2 -> McpAndSkillsTab(
                viewModel = viewModel,
                mcpServers = mcpServers,
                skills = skills,
            )
        }
    }
}
