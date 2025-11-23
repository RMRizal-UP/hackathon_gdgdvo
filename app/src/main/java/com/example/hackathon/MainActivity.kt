package com.example.hackathon

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.AttachMoney
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.hackathon.ui.theme.HackathonTheme
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.Locale

// Firebase Imports
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend

// 1. UPDATED DATA STRUCTURES
data class InventoryItem(
    val name: String,
    val quantity: Int, // Changed from var to val
    val price: Double = 0.0 // Changed from var to val
)

data class HistoryLog(
    val message: String,
    val type: String, // "SALE" or "RESTOCK"
    val timestamp: Long = System.currentTimeMillis()
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            HackathonTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    SariSariStoreApp()
                }
            }
        }
    }
}

@Composable
fun SariSariStoreApp() {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    // 2. STATE MANAGEMENT
    // Inventory with initial prices
    val inventory = remember { mutableStateListOf(
        InventoryItem("Piattos", 10, 20.0),
        InventoryItem("Coke Mismo", 24, 15.0),
        InventoryItem("Skyflakes", 50, 8.0)
    )}

    // History and Revenue
    val historyLogs = remember { mutableStateListOf<HistoryLog>() }
    var totalRevenue by remember { mutableStateOf(0.0) }

    var statusMessage by remember { mutableStateOf("Press mic to update inventory.") }
    var isLoading by remember { mutableStateOf(false) }

    // Initialize Gemini
    val generativeModel = remember {
        Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel("gemini-2.5-flash")
    }

    fun processInventoryCommand(spokenText: String) {
        coroutineScope.launch {
            isLoading = true
            statusMessage = "Processing..."

            try {
                // ... (Keep your existing prompt string logic here) ...
                val prompt = """
                    You are a smart Sari-Sari store assistant. Analyze: "$spokenText"
                    
                    Rules:
                    1. Identify the ITEM name (fix spelling).
                    2. Identify the QUANTITY.
                    3. Determine OPERATION:
                       - Map words like "bought", "restock", "add", "supply", "receive", "kuha", "dagdag" to "ADD".
                       - Map words like "sold", "remove", "benta", "bawas", "out" to "REMOVE".
                    4. Check for PRICE updates (e.g., "at 15 pesos"). If not mentioned, return -1.
                    
                    Return RAW JSON only:
                    {
                      "item_name": "String",
                      "quantity": "Int",
                      "operation": "ADD" or "REMOVE",
                      "price": Double
                    }
                """.trimIndent()

                val response = generativeModel.generateContent(prompt)
                val responseText = response.text?.replace("```json", "")?.replace("```", "")?.trim()

                if (responseText != null) {
                    val json = JSONObject(responseText)
                    val itemName = json.getString("item_name")
                    val qty = json.getInt("quantity")
                    val op = json.getString("operation")
                    val newPrice = json.optDouble("price", -1.0)

                    val index = inventory.indexOfFirst { it.name.equals(itemName, ignoreCase = true) }

                    if (index != -1) {
                        // --- FIXED LOGIC STARTS HERE ---
                        val currentItem = inventory[index]

                        // Calculate new price (use old one if -1)
                        val updatedPrice = if (newPrice > 0) newPrice else currentItem.price

                        if (op == "REMOVE") {
                            // SALE
                            if (currentItem.quantity >= qty) {
                                val newQuantity = currentItem.quantity - qty
                                val saleValue = qty * updatedPrice

                                // FORCE UI UPDATE: Replace item with a COPY containing new values
                                inventory[index] = currentItem.copy(quantity = newQuantity, price = updatedPrice)

                                totalRevenue += saleValue
                                statusMessage = "Sold $qty $itemName for ₱$saleValue"
                                historyLogs.add(0, HistoryLog("Sold $qty $itemName", "SALE"))
                            } else {
                                statusMessage = "Error: Not enough stock!"
                            }
                        } else {
                            // RESTOCK
                            val newQuantity = currentItem.quantity + qty

                            // FORCE UI UPDATE
                            inventory[index] = currentItem.copy(quantity = newQuantity, price = updatedPrice)

                            statusMessage = "Restocked $qty $itemName"
                            historyLogs.add(0, HistoryLog("Restocked $qty $itemName", "RESTOCK"))
                        }
                    } else {
                        // New Item Logic
                        if (op == "ADD") {
                            val priceToUse = if (newPrice > 0) newPrice else 0.0
                            inventory.add(InventoryItem(itemName, qty, priceToUse))
                            statusMessage = "Added new item: $itemName"
                            historyLogs.add(0, HistoryLog("New Item: $itemName", "RESTOCK"))
                        } else {
                            statusMessage = "Item $itemName not found."
                        }
                    }
                }
            } catch (e: Exception) {
                statusMessage = "Error: ${e.localizedMessage}"
                e.printStackTrace()
            } finally {
                isLoading = false
            }
        }
    }

    // Speech Launcher
    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spokenText = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.get(0)
            if (spokenText != null) processInventoryCommand(spokenText)
        }
    }

    // 4. UI LAYOUT
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // --- HEADER ---
        Text("Sari-Sari Tracker", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)

        // Status Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(text = statusMessage, modifier = Modifier.padding(16.dp))
        }

        // --- SUMMARY DASHBOARD ---
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            SummaryCard("Revenue", "₱${"%.2f".format(totalRevenue)}", Icons.Default.AttachMoney)
            SummaryCard("Total Items", "${inventory.sumOf { it.quantity }}", Icons.Default.History)
        }

        Divider()

        Text("Inventory", style = MaterialTheme.typography.titleMedium)

        // --- INVENTORY LIST ---
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(inventory) { item ->
                InventoryItemRow(item)
            }
        }

        Divider()
        Text("Recent History", style = MaterialTheme.typography.titleSmall)

        // --- HISTORY LOG (Mini List) ---
        LazyColumn(
            modifier = Modifier.height(100.dp), // Fixed height for history
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            items(historyLogs) { log ->
                Text(
                    text = "• ${log.message}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if(log.type == "SALE") Color(0xFF2E7D32) else Color.Blue
                )
            }
        }

        // --- MIC BUTTON ---
        Button(
            onClick = {
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                    putExtra(RecognizerIntent.EXTRA_PROMPT, "Try: 'Sold 2 Coke' or 'Restocked 10 Piattos'")
                }
                try { speechLauncher.launch(intent) } catch (e: Exception) { }
            },
            enabled = !isLoading,
            modifier = Modifier.fillMaxWidth().height(56.dp)
        ) {
            Icon(Icons.Filled.Mic, contentDescription = "Mic")
            Spacer(modifier = Modifier.width(8.dp))
            Text("Speak Command")
        }
    }
}

// UI COMPONENT FOR DASHBOARD
@Composable
fun SummaryCard(title: String, value: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Card(
        modifier = Modifier.width(160.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Icon(icon, contentDescription = null)
            Text(text = title, style = MaterialTheme.typography.labelMedium)
            Text(text = value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun InventoryItemRow(item: InventoryItem) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.medium)
            .padding(12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            Text(item.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("₱${item.price}", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
        }
        Text(
            "${item.quantity} pcs",
            style = MaterialTheme.typography.bodyLarge,
            color = if (item.quantity < 5) Color.Red else MaterialTheme.colorScheme.onSurface
        )
    }
}