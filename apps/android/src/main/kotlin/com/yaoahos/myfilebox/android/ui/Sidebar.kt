package com.yaoahos.myfilebox.android.ui

import com.yaoahos.myfilebox.android.BuildConfig

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val APP_VERSION = BuildConfig.VERSION_NAME

@Composable
fun AppSidebar(
    open: Boolean,
    onDismiss: () -> Unit,
    onSettings: () -> Unit,
    onTransfers: () -> Unit,
    onAbout: () -> Unit,
    onCheckUpdate: () -> Unit
) {
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = open,
            // 遮罩出场与抽屉同长（240ms）：只给 150ms 的话，抽屉还在滑、遮罩已经没了，
            // 后半段抽屉压在没有变暗的页面上，像闪了一下。
            enter = fadeIn(MotionTokens.FadeIn),
            exit = fadeOut(MotionTokens.ModalFadeOut)
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = .35f))
                    .clickable(onClick = onDismiss)
            )
        }
        AnimatedVisibility(
            visible = open,
            enter = slideInHorizontally(MotionTokens.ModalSlideIn) { -it } + fadeIn(MotionTokens.FadeIn),
            // 出场只滑不淡：抽屉是整块不透明面板，淡出会先变半透明再滑走，
            // 和遮罩的透明度叠在一起更花；滑满一屏宽度已经足够消失干净。
            exit = slideOutHorizontally(MotionTokens.ModalSlideOut) { -it }
        ) {
            Surface(
                modifier = Modifier.fillMaxHeight().width(292.dp),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 10.dp
            ) {
                Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 18.dp)) {
                    Row(Modifier.padding(top = 18.dp, bottom = 22.dp), verticalAlignment = Alignment.CenterVertically) {
                        AppBrandIcon(
                            modifier = Modifier.size(46.dp),
                            shape = RoundedCornerShape(13.dp)
                        )
                        Column(Modifier.padding(start = 11.dp)) {
                            Text("MyFileBox", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                            Text("本地 · 群晖 · 网络", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    SidebarItem(Icons.Outlined.Settings, "设置") { onDismiss(); onSettings() }
                    SidebarItem(Icons.Outlined.SwapVert, "传输中心") { onDismiss(); onTransfers() }
                    SidebarItem(Icons.Outlined.Info, "关于") { onDismiss(); onAbout() }
                    Spacer(Modifier.weight(1f))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = .5f))
                    Text(
                        "MyFileBox  $APP_VERSION",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(top = 14.dp)
                    )
                    Text(
                        "群晖 NAS 文件管理客户端",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                    TextButton(onClick = onCheckUpdate, modifier = Modifier.padding(top = 3.dp, bottom = 8.dp)) {
                        Icon(Icons.Outlined.Refresh, null, modifier = Modifier.size(15.dp))
                        Text("检查更新", fontSize = 12.sp, modifier = Modifier.padding(start = 5.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun SidebarItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    val itemInteraction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .pressFeedback(itemInteraction, radius = 14.dp)
            .hapticClickable(interactionSource = itemInteraction, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Text(label, fontSize = 14.sp, modifier = Modifier.padding(start = 12.dp))
    }
}
