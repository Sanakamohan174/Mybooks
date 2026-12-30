package com.bookshelf.expenses.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.LocalGroceryStore
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bookshelf.expenses.core.Categories
import com.bookshelf.expenses.core.Money
import com.bookshelf.expenses.core.Months
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun categoryIcon(name: String): ImageVector = when (Categories.byName(name).icon) {
    "food" -> Icons.Filled.Restaurant
    "groceries" -> Icons.Filled.LocalGroceryStore
    "transport" -> Icons.Filled.DirectionsCar
    "fuel" -> Icons.Filled.LocalGasStation
    "shopping" -> Icons.Filled.ShoppingBag
    "bills" -> Icons.Filled.Receipt
    "rent" -> Icons.Filled.Home
    "entertainment" -> Icons.Filled.Movie
    "health" -> Icons.Filled.LocalHospital
    "travel" -> Icons.Filled.Flight
    "education" -> Icons.Filled.School
    "personal" -> Icons.Filled.Spa
    "investment" -> Icons.Filled.ShowChart
    "transfer" -> Icons.Filled.SwapHoriz
    "cash" -> Icons.Filled.Payments
    "income" -> Icons.Filled.Savings
    "bank" -> Icons.Filled.AccountBalance
    else -> Icons.Filled.Category
}

fun categoryColor(name: String) = Color(Categories.byName(name).color)

@Composable
fun CategoryBadge(name: String, size: Dp = 40.dp) {
    val c = categoryColor(name)
    Box(
        Modifier.size(size).clip(CircleShape).background(c.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
    ) { Icon(categoryIcon(name), null, tint = c, modifier = Modifier.size(size * 0.5f)) }
}

private val avatarColors = listOf(0xFF5C6BC0, 0xFF26A69A, 0xFFEF6C00, 0xFFAB47BC, 0xFF42A5F5, 0xFFEC407A, 0xFF8D6E63, 0xFF7CB342)

@Composable
fun Avatar(name: String, size: Dp = 40.dp) {
    val c = Color(avatarColors[(name.hashCode() and 0x7fffffff) % avatarColors.size])
    val initials = name.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1).uppercase() }.ifEmpty { "?" }
    Box(Modifier.size(size).clip(CircleShape).background(c), contentAlignment = Alignment.Center) {
        Text(initials, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = (size.value * 0.38f).sp)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackBar(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    TopAppBar(
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
        actions = { actions() },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
        // The screen's Scaffold already leaves room for the status bar.
        windowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
    )
}

@Composable
fun MonthSwitcher(month: Int, onChange: (Int) -> Unit, modifier: Modifier = Modifier) {
    val now = Months.of(System.currentTimeMillis())
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onChange(month - 1) }) { Icon(Icons.Filled.ChevronLeft, "Previous month") }
        Text(Months.label(month), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
        IconButton(onClick = { onChange(month + 1) }, enabled = month < now) { Icon(Icons.Filled.ChevronRight, "Next month") }
    }
}

@Composable
fun SectionCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Card(
        modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        elevation = CardDefaults.cardElevation(0.dp),
    ) { Column(Modifier.padding(16.dp)) { content() } }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        if (action != null) Text(action, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onAction).padding(6.dp))
    }
}

@Composable
fun BalanceText(amount: Long, modifier: Modifier = Modifier, small: Boolean = false) {
    val (label, color) = when {
        amount > 0 -> "owes you ${Money.format(amount)}" to Owed
        amount < 0 -> "you owe ${Money.format(-amount)}" to Owe
        else -> "settled up" to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Text(label, color = color, style = if (small) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium, modifier = modifier)
}

@Composable
fun EmptyState(title: String, body: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun HSpace(w: Dp) = Spacer(Modifier.width(w))

private val dayFmt = SimpleDateFormat("EEE, d MMM", Locale.getDefault())
private val dayYearFmt = SimpleDateFormat("d MMM yyyy", Locale.getDefault())
private val timeFmt = SimpleDateFormat("h:mm a", Locale.getDefault())
fun dayLabel(t: Long): String = dayFmt.format(Date(t))
fun dateLabel(t: Long): String = dayYearFmt.format(Date(t))
fun timeLabel(t: Long): String = timeFmt.format(Date(t))
