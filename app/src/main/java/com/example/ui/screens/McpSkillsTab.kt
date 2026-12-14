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
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.agents.DeveloperSkillsCatalog
import com.example.agents.SkillPreset
import com.example.data.local.McpServerEntity
import com.example.data.local.SkillEntity
import com.example.ui.components.PrecisionCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.bringIntoViewOnFocus
import com.example.ui.theme.AmberDarkBg
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.CoralDarkBg
import com.example.ui.theme.CoralError
import com.example.ui.theme.EmeraldDarkBg
import com.example.ui.theme.EmeraldOnline
import com.example.ui.theme.IndigoDarkBg
import com.example.ui.theme.IndigoThinking
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.viewmodel.AgentServerViewModel

@Composable
fun McpAndSkillsTab(
    viewModel: AgentServerViewModel,
    mcpServers: List<McpServerEntity>,
    skills: List<SkillEntity>,
) {
    var selectedCategory by remember { mutableStateOf("ALL") }
    var expandedSkillId by remember { mutableStateOf<String?>(null) }
    var showCustomSkillForm by remember { mutableStateOf(false) }

    var customSkillName by remember { mutableStateOf("") }
    var customSkillCategory by remember { mutableStateOf("APP_DEV") }
    var customSkillDesc by remember { mutableStateOf("") }
    var customSkillPrompt by remember { mutableStateOf("") }

    var mcpName by remember { mutableStateOf("") }
    var mcpUrl by remember { mutableStateOf("http://127.0.0.1:3001/sse") }
    var mcpTransport by remember { mutableStateOf("SSE") }
    var mcpTools by remember { mutableStateOf("search_docs,read_schema") }

    val enabledCount = remember(skills) { skills.count { it.enabled } }
    val filteredSkills = remember(skills, selectedCategory) {
        if (selectedCategory == "ALL") skills
        else skills.filter { it.scope.equals(selectedCategory, ignoreCase = true) }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("mcp_skills_list"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 64.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. Pro AI Developer Skills Pack Header + One-Tap Presets
        item {
            PrecisionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Pro AI Developer Skills", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Karpathy · Anthropic Harness · MCP · UX/UI · AppSec · AppDev",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    StatusPill(
                        text = "$enabledCount / ${skills.size} ON",
                        containerColor = EmeraldDarkBg,
                        contentColor = EmeraldOnline,
                        icon = Icons.Outlined.Bolt,
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Every enabled skill is automatically injected into Chat, Studio, and the Agentic Harness.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "One-Tap Developer Presets:",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SkillPreset.entries) { preset ->
                        FilledTonalButton(
                            onClick = { viewModel.applySkillPreset(preset) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("skill_preset_${preset.name}"),
                        ) {
                            Text(preset.displayName, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(DeveloperSkillsCatalog.filterCategories) { (key, label) ->
                        FilterChip(
                            selected = selectedCategory == key,
                            onClick = { selectedCategory = key },
                            label = { Text(label) },
                            modifier = Modifier.testTag("skill_cat_$key"),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { showCustomSkillForm = !showCustomSkillForm },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("toggle_custom_skill_form_btn"),
                ) {
                    Icon(
                        if (showCustomSkillForm) Icons.Outlined.ExpandLess else Icons.Outlined.Add,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (showCustomSkillForm) "Hide Custom Skill Builder" else "Create Custom Developer Skill")
                }

                if (showCustomSkillForm) {
                    Spacer(modifier = Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(listOf("KARPATHY", "ANTHROPIC", "MCP", "UX_UI", "SECURITY", "APP_DEV")) { cat ->
                            FilterChip(
                                selected = customSkillCategory == cat,
                                onClick = { customSkillCategory = cat },
                                label = { Text(cat) },
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = customSkillName,
                        onValueChange = { customSkillName = it },
                        label = { Text("Skill Name (e.g. Flutter Clean Architecture)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .bringIntoViewOnFocus(),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = customSkillDesc,
                        onValueChange = { customSkillDesc = it },
                        label = { Text("Short Summary") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .bringIntoViewOnFocus(),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = customSkillPrompt,
                        onValueChange = { customSkillPrompt = it },
                        label = { Text("System Rules / Skill Prompt Template") },
                        minLines = 3,
                        modifier = Modifier
                            .fillMaxWidth()
                            .bringIntoViewOnFocus(),
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = {
                            viewModel.addCustomSkill(customSkillName, customSkillCategory, customSkillDesc, customSkillPrompt)
                            customSkillName = ""
                            customSkillDesc = ""
                            customSkillPrompt = ""
                            showCustomSkillForm = false
                        },
                        enabled = customSkillName.isNotBlank() && customSkillPrompt.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Save & Activate Skill")
                    }
                }
            }
        }

        // 2. Filtered Skills List
        items(filteredSkills, key = { it.id }) { skill ->
            val isExpanded = expandedSkillId == skill.id
            val (badgeBg, badgeFg) = skillCategoryColors(skill.scope)
            PrecisionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = if (skill.scope == "SECURITY") Icons.Outlined.Security else Icons.Outlined.Extension,
                                contentDescription = null,
                                tint = badgeFg,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = skill.name,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            StatusPill(
                                text = skill.scope,
                                containerColor = badgeBg,
                                contentColor = badgeFg,
                            )
                            Text(
                                text = "v${skill.version}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Switch(
                        checked = skill.enabled,
                        onCheckedChange = { viewModel.toggleSkill(skill) },
                        modifier = Modifier.testTag("skill_toggle_${skill.id}"),
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = skill.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = { expandedSkillId = if (isExpanded) null else skill.id },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Icon(
                            if (isExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (isExpanded) "Hide Rules" else "Inspect Rules", style = MaterialTheme.typography.labelSmall)
                    }
                    if (skill.id.startsWith("skill_custom_")) {
                        IconButton(onClick = { viewModel.deleteSkill(skill.id) }) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete custom skill")
                        }
                    }
                }

                if (isExpanded) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = skill.promptTemplate,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
            }
        }

        // 3. MCP Server Registry
        item {
            Spacer(modifier = Modifier.height(4.dp))
            SectionHeader(
                title = "MCP Server Registry",
                subtitle = "Model Context Protocol · Tool allowlists & untrusted-output isolation enforced",
            )
        }

        item {
            PrecisionCard {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf("SSE", "STREAMABLE_HTTP", "STDIO_BRIDGE")) { t ->
                        FilterChip(
                            selected = mcpTransport == t,
                            onClick = { mcpTransport = t },
                            label = { Text(t) },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = mcpName,
                    onValueChange = { mcpName = it },
                    label = { Text("Server Name (e.g. GitHub / Local Docs / Figma MCP)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewOnFocus(),
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = mcpUrl,
                    onValueChange = { mcpUrl = it },
                    label = { Text("Endpoint URL") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewOnFocus(),
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = mcpTools,
                    onValueChange = { mcpTools = it },
                    label = { Text("Allowed Tool Names (comma-separated)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewOnFocus(),
                )
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = {
                        viewModel.addMcpServer(mcpName, mcpUrl, mcpTransport, mcpTools)
                        mcpName = ""
                    },
                    enabled = mcpName.isNotBlank() && mcpUrl.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Register MCP Server")
                }
            }
        }

        items(mcpServers, key = { it.id }) { srv ->
            PrecisionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(srv.name, style = MaterialTheme.typography.titleSmall)
                        Text(
                            "${srv.transport} · ${srv.endpointUrl}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            "Allowlist: ${srv.allowedTools}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Switch(checked = srv.enabled, onCheckedChange = { viewModel.toggleMcpServer(srv) })
                    IconButton(onClick = { viewModel.deleteMcpServer(srv.id) }) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete MCP server")
                    }
                }
            }
        }
    }
}

@Composable
private fun skillCategoryColors(scope: String) = when (scope.uppercase()) {
    "KARPATHY" -> IndigoDarkBg to IndigoThinking
    "ANTHROPIC" -> EmeraldDarkBg to EmeraldOnline
    "MCP" -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
    "UX_UI" -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
    "SECURITY" -> CoralDarkBg to CoralError
    "APP_DEV" -> AmberDarkBg to AmberWarn
    else -> MaterialTheme.colorScheme.surfaceContainer to MaterialTheme.colorScheme.onSurface
}
