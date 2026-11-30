package com.yaoahos.myfilebox.android.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.yaoahos.myfilebox.android.R

/**
 * 品牌图标：与桌面自适应图标共用同一张「蓝底 + 白色双文件夹」原图
 * （`ic_app_brand.png`），只是裁成不同圆角。
 *
 * 这里刻意不拆成「底色 + 前景」两层，也不用 Material 主题色铺底：
 * 两处的文件夹占背景的比例必须一致（桌面图标 78.6% 宽，应用内同一张图铺满方形
 * 容器即同一比例），拆层或换底色都会让同一张图标在不同地方看着大小不一。
 * 圆角由调用方按尺寸给，保持各处原有观感。
 */
@Composable
fun AppBrandIcon(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(13.dp),
    contentDescription: String? = null
) {
    Box(modifier.clip(shape)) {
        Image(
            painter = painterResource(R.drawable.ic_app_brand),
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
    }
}
