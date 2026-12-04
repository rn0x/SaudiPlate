package com.saudiplate.alpr.ui.about

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.saudiplate.alpr.BuildConfig
import com.saudiplate.alpr.R

private const val GITHUB_URL = "https://github.com/rn0x/SaudiPlate"
private const val PHONE = "+966553556010"
private const val EMAIL = "rn0x.me@gmail.com"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current

    fun open(url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Throwable) {
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text("عن التطبيق") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF0B1220)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(96.dp)
                                .clip(RoundedCornerShape(24.dp))
                                .background(Color(0xFF006C35)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Image(
                                painter = painterResource(R.drawable.ic_launcher_photo),
                                contentDescription = "أيقونة SaudiPlate",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "SaudiPlate",
                            style = MaterialTheme.typography.headlineSmall,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            "الإصدار ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.7f),
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "قراءة لوحات المركبات السعودية بالكامل على الجهاز، " +
                                "بدون إرسال الصور إلى خادم.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.85f),
                        )
                    }
                }
            }

            item {
                AboutCard(title = "المطور") {
                    InfoRow(Icons.Default.Code, "rn0x")
                    Text(
                        "تطوير وتصميم تطبيق أندرويد أصلي باستخدام Kotlin وJetpack Compose " +
                            "وONNX Runtime، مع واجهة عربية كاملة ودعم RTL.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item {
                AboutCard(title = "التواصل") {
                    TextButton(onClick = { open("tel:$PHONE") }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Phone, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(PHONE)
                    }
                    TextButton(onClick = { open("mailto:$EMAIL") }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Email, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(EMAIL)
                    }
                    TextButton(onClick = { open(GITHUB_URL) }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Public, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("GitHub · rn0x/SaudiPlate")
                    }
                }
            }

            item {
                AboutCard(title = "المحرك والنماذج") {
                    Text(
                        "• كشف اللوحات: YOLOv8 مخصص للوحات السعودية.\n" +
                            "• قراءة الحروف والأرقام: كاشف أحرف مستقل.\n" +
                            "• النموذج الافتراضي: INT8 بدقة 640×640 على CPU للسرعة.\n" +
                            "• نموذج الدقة: FP32 اختياري من الإعدادات.\n" +
                            "• المعالجة: ONNX Runtime Android، دون اتصال بالإنترنت.\n" +
                            "• بيانات المدن والدول: GeoNames (CC BY 4.0).",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    TextButton(onClick = { open("https://www.geonames.org/") }) {
                        Text("GeoNames · CC BY 4.0")
                    }
                }
            }

            item {
                AboutCard(title = "الخصوصية") {
                    Text(
                        "الصور والمشاهدات والإحداثيات وقائمة المراقبة تُحفظ محليًا في " +
                            "قاعدة بيانات الجهاز فقط. لا يوجد حساب أو خادم أو تتبع. " +
                            "المشاركة تتم فقط عندما تختار أنت تطبيق المشاركة.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            item {
                AboutCard(title = "الترخيص") {
                    Text(
                        "المحرك والنماذج مشتقة من Ultralytics YOLOv8 ومرخصة AGPL-3.0. " +
                            "ONNX Runtime مرخص MIT. توزيع التطبيق أو استخدامه تجاريًا " +
                            "يتطلب الالتزام بـ AGPL-3.0 أو الحصول على ترخيص تجاري مناسب. " +
                            "راجع LICENSE وTHIRD_PARTY_NOTICES في المستودع.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    TextButton(onClick = { open("$GITHUB_URL#license") }) {
                        Icon(Icons.Default.Info, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("عرض الترخيص على GitHub")
                    }
                }
            }

            item {
                Text(
                    "صُنع في السعودية · © ${java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)} rn0x",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun AboutCard(title: String, content: @Composable () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
private fun InfoRow(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}
