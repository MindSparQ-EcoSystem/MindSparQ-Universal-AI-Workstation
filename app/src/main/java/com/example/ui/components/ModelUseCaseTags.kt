package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.data.local.CatalogModelEntity
import com.example.runtime.HfGgufRepoSummary

/**
 * Infers concise, plain-language use-case tags (e.g. Coding, Vision / Image, General Chat,
 * Fast & Light, Reasoning, Documents, Uncensored) so users immediately know what each model is best for.
 */
object ModelPurposeHelper {

    fun tagsForCatalogModel(model: CatalogModelEntity): List<String> {
        val text = "${model.modelId} ${model.displayName} ${model.family} ${model.pricingSummary}".lowercase()
        val inputs = model.inputModalities.lowercase()
        val tags = LinkedHashSet<String>()

        if (inputs.contains("image") || text.contains("vision") || text.contains("vl") || text.contains("banana")) {
            tags.add("Vision / Image")
        }
        if (text.contains("coder") || text.contains("codestral") || text.contains("code") ||
            text.contains("claude") || text.contains("hydrogen") || text.contains("deepseek") || text.contains("qwen")
        ) {
            tags.add("Coding")
        }
        if (text.contains("r1") || text.contains("reason") || text.contains("o1") || text.contains("o3") ||
            text.contains("thinking") || text.contains("argon") || text.contains("hydrogen")
        ) {
            tags.add("Reasoning")
        }
        if (text.contains("flash-lite") || text.contains("mini") || text.contains("haiku") || text.contains("flash")) {
            tags.add("Fast Chat")
        }
        if (inputs.contains("document") || inputs.contains("audio") || model.contextLength >= 128_000) {
            tags.add("Docs & Long Context")
        }
        if (model.toolCalling.equals("TRUE", ignoreCase = true)) {
            tags.add("Agents & Tools")
        }
        if (listOf("dolphin", "abliterat", "uncensor", "hermes", "venice", "mythomax", "noromaid").any { text.contains(it) }) {
            tags.add("Uncensored")
        }
        if (tags.isEmpty()) {
            tags.add("General Chat")
        }
        return tags.take(4)
    }

    fun tagsForHfRepo(repo: HfGgufRepoSummary): List<String> {
        val text = "${repo.repoId} ${repo.tags.joinToString(" ")}".lowercase()
        val tags = LinkedHashSet<String>()

        if (text.contains("coder") || text.contains("code") || text.contains("starcoder") || text.contains("devstral")) {
            tags.add("Coding")
        }
        if (text.contains("vl") || text.contains("vision") || text.contains("llava") || text.contains("moondream") || text.contains("pixtral")) {
            tags.add("Vision / Image")
        }
        if (text.contains("r1") || text.contains("qwq") || text.contains("reason") || text.contains("math") || text.contains("think")) {
            tags.add("Math & Reasoning")
        }
        if (repo.isUncensored) {
            tags.add("Uncensored")
        }
        if (text.contains("0.5b") || text.contains("1b") || text.contains("1.5b") || text.contains("2b") || text.contains("3b")) {
            tags.add("Fast Mobile")
        }
        if (text.contains("instruct") || text.contains("chat") || tags.isEmpty()) {
            tags.add("General Chat")
        }
        return tags.take(4)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UseCaseTagRow(
    tags: List<String>,
    modifier: Modifier = Modifier,
) {
    if (tags.isEmpty()) return
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        tags.forEach { tag ->
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                shape = RoundedCornerShape(6.dp),
            ) {
                Text(
                    text = tag,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                )
            }
        }
    }
}
