package com.hk1box.tgtv.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.hk1box.tgtv.tg.Tg
import org.drinkless.tdlib.TdApi

@Composable
fun LoginScreen(state: TdApi.AuthorizationState?) {
    val error by Tg.authError.collectAsState()
    Box(Modifier.fillMaxSize().background(Bg).padding(24.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 720.dp).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("登录 Telegram", fontSize = 28.sp, color = Color.White)
            when (state) {
                is TdApi.AuthorizationStateWaitOtherDeviceConfirmation -> QrLogin(state.link)
                is TdApi.AuthorizationStateWaitPassword -> PasswordLogin(state.passwordHint)
                is TdApi.AuthorizationStateWaitCode, is TdApi.AuthorizationStateWaitEmailAddress,
                is TdApi.AuthorizationStateWaitEmailCode, is TdApi.AuthorizationStateWaitRegistration,
                is TdApi.AuthorizationStateWaitPremiumPurchase ->
                    Message("这个账号不能用扫码登录（${state.javaClass.simpleName}）。\n请先在手机 Telegram 上完成注册/登录，再回来扫码。")
                is TdApi.AuthorizationStateLoggingOut, is TdApi.AuthorizationStateClosing, is TdApi.AuthorizationStateClosed ->
                    Waiting("正在退出…")
                else -> Waiting("正在连接 Telegram…")
            }
            error?.let { Text(it, color = Color(0xFFFF8A80), fontSize = 16.sp, textAlign = TextAlign.Center) }
        }
    }
}

@Composable
private fun Waiting(text: String) {
    CircularProgressIndicator(color = Accent)
    Text(text, color = TextDim, fontSize = 18.sp)
}

@Composable
private fun Message(text: String) {
    Text(text, color = Color.White, fontSize = 18.sp, textAlign = TextAlign.Center)
}

@Composable
private fun QrLogin(link: String) {
    val bmp = remember(link) { qrBitmap(link, 360) }
    val qr = @Composable {
        Image(
            bmp.asImageBitmap(), contentDescription = "登录二维码",
            filterQuality = FilterQuality.None,
            modifier = Modifier.size(260.dp).clip(RoundedCornerShape(12.dp)).background(Color.White).padding(10.dp),
        )
    }
    val steps = @Composable {
        Column(Modifier.width(320.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("用手机扫码登录", fontSize = 22.sp, color = Color.White)
            Text("1. 在手机上打开 Telegram", fontSize = 17.sp, color = TextDim)
            Text("2. 设置 → 设备 → 连接桌面设备", fontSize = 17.sp, color = TextDim)
            Text("3. 扫描这个二维码", fontSize = 17.sp, color = TextDim)
            Spacer(Modifier.height(4.dp))
            Text("二维码会自动刷新", fontSize = 14.sp, color = TextDim)
        }
    }
    BoxWithConstraints {
        if (maxWidth >= 640.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(32.dp), verticalAlignment = Alignment.CenterVertically) { qr(); steps() }
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) { qr(); steps() }
        }
    }
}

@Composable
private fun PasswordLogin(hint: String) {
    var password by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    InitialFocus(focus)
    Text("这个账号开启了两步验证，请输入密码", color = Color.White, fontSize = 18.sp)
    OutlinedTextField(
        value = password,
        onValueChange = { password = it },
        label = { Text(if (hint.isNotEmpty()) "密码（提示：$hint）" else "密码") },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { if (password.isNotEmpty()) Tg.checkPassword(password) }),
        modifier = Modifier.width(420.dp).focusRequester(focus),
    )
    Box(Modifier.focusCard { if (password.isNotEmpty()) Tg.checkPassword(password) }.padding(horizontal = 32.dp, vertical = 12.dp)) {
        Text("登录", color = Color.White, fontSize = 18.sp)
    }
}

private fun qrBitmap(text: String, size: Int): Bitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
    val px = IntArray(m.width * m.height) { i -> if (m.get(i % m.width, i / m.width)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
    return Bitmap.createBitmap(px, m.width, m.height, Bitmap.Config.ARGB_8888)
}
