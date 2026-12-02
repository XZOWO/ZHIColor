package com.naivety.zhicolor.update

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import com.naivety.zhicolor.R

@Composable
fun UpdateFeedbackEffect(viewModel: UpdateViewModel) {
    val state = viewModel.state
    val context = LocalContext.current
    LaunchedEffect(state.feedbackId, state.feedback) {
        val feedback = state.feedback ?: return@LaunchedEffect
        val resource = when (feedback) {
            UpdateFeedback.OPEN_FAILED -> R.string.update_open_failed
            UpdateFeedback.OPERATION_FAILED -> state.feedbackMessageRes ?: R.string.update_operation_failed
            UpdateFeedback.INSTALLED -> R.string.update_installed
            UpdateFeedback.CURRENT, UpdateFeedback.FAILED -> null
        }
        if (resource != null) {
            Toast.makeText(context, resource, Toast.LENGTH_SHORT).show()
        }
        viewModel.consumeFeedback(state.feedbackId)
    }
}
