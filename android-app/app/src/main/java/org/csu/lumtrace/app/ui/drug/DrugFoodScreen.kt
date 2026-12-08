package org.csu.lumtrace.app.ui.drug

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import org.csu.lumtrace.app.data.ApiClient
import org.csu.lumtrace.app.data.ApiException
import org.csu.lumtrace.app.data.DrugFoodDto
import org.csu.lumtrace.app.data.LocalDrugFood
import org.csu.lumtrace.app.data.OfflineMode

data class DrugFoodUiState(
    val keyword: String = "",
    val loading: Boolean = false,
    val result: DrugFoodDto? = null,
    val error: String? = null,
    val offline: Boolean = false,
    val searched: Boolean = false
)

class DrugFoodViewModel : ViewModel() {

    var uiState by mutableStateOf(DrugFoodUiState())
        private set

    private val context get() = ApiClient.appContext

    fun setKeyword(value: String) {
        uiState = uiState.copy(keyword = value, error = null)
    }

    fun search(name: String = uiState.keyword) {
        val query = name.trim()
        if (query.isEmpty()) {
            uiState = uiState.copy(error = "请输入药品名称")
            return
        }
        uiState = uiState.copy(keyword = query, loading = true, error = null, searched = true)
        viewModelScope.launch {
            // 手动离线：直接查内置库，不等网络超时
            if (OfflineMode.isForced(context)) {
                applyLocal(query)
                return@launch
            }
            try {
                val result = ApiClient.service().drugFood(query)
                if (!result.isSuccess) throw ApiException(result.code, result.message ?: "查询失败")
                uiState = uiState.copy(loading = false, result = result.requireData(), offline = false)
            } catch (e: Exception) {
                // 未登录（401）或后端不可用：退回内置知识库
                applyLocal(query)
            }
        }
    }

    private fun applyLocal(query: String) {
        val entry = LocalDrugFood.query(query)
        val data = if (entry != null) LocalDrugFood.toDto(entry) else LocalDrugFood.notFound(query)
        uiState = uiState.copy(loading = false, result = data, offline = true, error = null)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DrugFoodScreen(
    onBack: () -> Unit,
    viewModel: DrugFoodViewModel = viewModel()
) {
    val state = viewModel.uiState

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("用药禁忌") },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text("返回") }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            if (state.offline) {
                Surface(color = MaterialTheme.colorScheme.tertiaryContainer) {
                    Text(
                        "离线知识库：与后端内置规则一致，可断网演示",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
                Spacer(Modifier.height(12.dp))
            }

            OutlinedTextField(
                value = state.keyword,
                onValueChange = viewModel::setKeyword,
                label = { Text("药品名称") },
                placeholder = { Text("如：头孢克肟、二甲双胍") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = { viewModel.search() },
                enabled = !state.loading,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Text("查询禁忌")
            }

            Spacer(Modifier.height(12.dp))
            Text(
                "常用药品",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LocalDrugFood.hotNames.forEach { name ->
                    FilterChip(
                        selected = state.keyword == name,
                        onClick = { viewModel.search(name) },
                        label = { Text(name) }
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            when {
                state.loading -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }

                state.result != null -> DrugFoodCard(state.result)

                state.error != null -> Text(
                    state.error,
                    color = MaterialTheme.colorScheme.error
                )

                !state.searched -> Text(
                    "输入药品名称，查询服药期间的饮食禁忌与饮食建议。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(20.dp))
            Text(
                "本内容仅供参考，不能替代执业医师；用药请遵医嘱。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DrugFoodCard(data: DrugFoodDto) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    data.drugName,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    when (data.source) {
                        "LLM" -> "AI 整理"
                        "LOCAL" -> "内置库"
                        else -> "规则库"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(12.dp))
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("禁忌", style = MaterialTheme.typography.labelMedium)
                    Text(
                        data.forbidFood?.takeIf { it.isNotBlank() } ?: "暂无明确禁忌记录",
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("饮食建议", style = MaterialTheme.typography.labelMedium)
                    Text(
                        data.suggestFood?.takeIf { it.isNotBlank() } ?: "保持清淡均衡饮食",
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
            }

            val tip = data.tip
            if (!tip.isNullOrBlank()) {
                Spacer(Modifier.height(12.dp))
                Text("说明：" + tip, style = MaterialTheme.typography.bodyMedium)
            }

            val disclaimer = data.disclaimer
            if (!disclaimer.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    disclaimer,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
