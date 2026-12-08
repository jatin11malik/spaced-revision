package com.spacedrevision.clone

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

enum class Rating(val label: String) {
    AGAIN("Again"),
    HARD("Hard"),
    GOOD("Good"),
    EASY("Easy")
}

data class StudyItem(
    val id: Int,
    val topic: String,
    val question: String,
    val answerOrOptionA: String,
    val optionB: String? = null,
    val optionC: String? = null,
    val optionD: String? = null,
    val correctIndex: Int = 0,
    val explanation: String,
    val intervalDays: Int = 1,
    val easeFactor: Double = 2.5,
    val dueAtMillis: Long = System.currentTimeMillis()
) {
    val isMcq: Boolean get() = optionB != null && optionC != null && optionD != null

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("topic", topic)
        put("question", question)
        put("answerOrOptionA", answerOrOptionA)
        put("optionB", optionB)
        put("optionC", optionC)
        put("optionD", optionD)
        put("correctIndex", correctIndex)
        put("explanation", explanation)
        put("intervalDays", intervalDays)
        put("easeFactor", easeFactor)
        put("dueAtMillis", dueAtMillis)
    }

    companion object {
        fun fromJson(obj: JSONObject): StudyItem = StudyItem(
            id = obj.getInt("id"),
            topic = obj.getString("topic"),
            question = obj.getString("question"),
            answerOrOptionA = obj.getString("answerOrOptionA"),
            optionB = obj.optString("optionB").takeIf { it.isNotEmpty() && it != "null" },
            optionC = obj.optString("optionC").takeIf { it.isNotEmpty() && it != "null" },
            optionD = obj.optString("optionD").takeIf { it.isNotEmpty() && it != "null" },
            correctIndex = obj.optInt("correctIndex", 0),
            explanation = obj.optString("explanation", ""),
            intervalDays = obj.optInt("intervalDays", 1),
            easeFactor = obj.optDouble("easeFactor", 2.5),
            dueAtMillis = obj.optLong("dueAtMillis", System.currentTimeMillis())
        )
    }
}

object StorageHelper {
    private const val PREFS_NAME = "spaced_revision_pro_prefs"
    private const val KEY_ITEMS = "study_items_json"

    fun loadItems(context: Context): List<StudyItem> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_ITEMS, null) ?: return defaultItems()
        return try {
            val arr = JSONArray(raw)
            List(arr.length()) { i -> StudyItem.fromJson(arr.getJSONObject(i)) }
        } catch (_: Exception) {
            defaultItems()
        }
    }

    fun saveItems(context: Context, items: List<StudyItem>) {
        val arr = JSONArray()
        items.forEach { arr.put(it.toJson()) }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ITEMS, arr.toString())
            .apply()
    }

    private fun defaultItems(): List<StudyItem> = listOf(
        StudyItem(
            id = 1,
            topic = "Endocrine Emergencies",
            question = "First-line drug sequence in Thyroid Storm?",
            answerOrOptionA = "Beta-blocker (Propranolol) -> Thionamide (PTU/Methimazole) -> Potassium Iodide (1 hr after thionamide) -> Glucocorticoid.",
            explanation = "Block hormone synthesis first before giving iodine so you do not fuel further T3/T4 production."
        ),
        StudyItem(
            id = 2,
            topic = "Electrolytes & Parathyroid",
            question = "Chvostek and Trousseau signs indicate which acute imbalance?",
            answerOrOptionA = "Hypocalcemia",
            optionB = "Hypercalcemia",
            optionC = "Hyperkalemia",
            optionD = "Hyponatremia",
            correctIndex = 0,
            explanation = "Low extracellular calcium increases neuromuscular excitability, triggering tetany signs."
        ),
        StudyItem(
            id = 3,
            topic = "Memory Science",
            question = "What is the spacing effect in long-term retention?",
            answerOrOptionA = "Reviewing right before forgetting -> extends recall interval -> strengthens memory consolidation.",
            explanation = "Spacing reviews across increasing intervals outperforms massed cramming."
        )
    )
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                SpacedRevisionApp()
            }
        }
    }
}

@Composable
fun SpacedRevisionApp() {
    val context = LocalContext.current
    val now = System.currentTimeMillis()
    var itemsList by remember { mutableStateOf(StorageHelper.loadItems(context)) }

    var selectedTab by remember { mutableIntStateOf(0) }
    var streakDays by remember { mutableIntStateOf(1) }
    var reviewedToday by remember { mutableIntStateOf(0) }
    var correctCount by remember { mutableIntStateOf(0) }
    var totalAttempts by remember { mutableIntStateOf(0) }

    val dueQueue = itemsList.filter { it.dueAtMillis <= now }
    val currentCard = dueQueue.firstOrNull()
    var showAnswer by remember(currentCard?.id) { mutableStateOf(false) }
    var selectedMcqOption by remember(currentCard?.id) { mutableStateOf<Int?>(null) }

    var newTopic by remember { mutableStateOf("") }
    var newQuestion by remember { mutableStateOf("") }
    var newAnswer by remember { mutableStateOf("") }
    var newExplanation by remember { mutableStateOf("") }

    fun updateAndSave(newList: List<StudyItem>) {
        itemsList = newList
        StorageHelper.saveItems(context, newList)
    }

    fun applyRating(item: StudyItem, rating: Rating, wasCorrect: Boolean = rating != Rating.AGAIN) {
        val updatedEase = (item.easeFactor + when (rating) {
            Rating.AGAIN -> -0.20
            Rating.HARD -> -0.05
            Rating.GOOD -> 0.05
            Rating.EASY -> 0.15
        }).coerceIn(1.3, 3.0)

        val nextInterval = when (rating) {
            Rating.AGAIN -> 1
            Rating.HARD -> maxOf(1, (item.intervalDays * 0.8).toInt())
            Rating.GOOD -> maxOf(1, (item.intervalDays * updatedEase).toInt().coerceAtMost(30))
            Rating.EASY -> maxOf(3, (item.intervalDays * updatedEase * 1.3).toInt().coerceAtMost(60))
        }

        val nextDue = System.currentTimeMillis() + TimeUnit.DAYS.toMillis(nextInterval.toLong())
        updateAndSave(
            itemsList.map {
                if (it.id == item.id) {
                    it.copy(intervalDays = nextInterval, easeFactor = updatedEase, dueAtMillis = nextDue)
                } else it
            }
        )
        reviewedToday += 1
        totalAttempts += 1
        if (wasCorrect) correctCount += 1
        showAnswer = false
        selectedMcqOption = null
    }

    Scaffold(
        topBar = {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Spaced Revision Pro",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(4.dp))
                val accuracy = if (totalAttempts == 0) 100 else (correctCount * 100) / totalAttempts
                Text(
                    text = "Streak: ${streakDays}d  |  Reviewed: $reviewedToday  |  Due: ${dueQueue.size}  |  Accuracy: $accuracy%",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(modifier = Modifier.height(8.dp))
                TabRow(selectedTabIndex = selectedTab) {
                    Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }) {
                        Text("Revise (${dueQueue.size})", modifier = Modifier.padding(12.dp))
                    }
                    Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }) {
                        Text("Add Card", modifier = Modifier.padding(12.dp))
                    }
                    Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }) {
                        Text("Decks (${itemsList.size})", modifier = Modifier.padding(12.dp))
                    }
                }
            }
        }
    ) { padding ->
        when (selectedTab) {
            0 -> {
                Column(
                    modifier = Modifier
                        .padding(padding)
                        .padding(16.dp)
                        .fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (currentCard == null) {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(20.dp)) {
                                Text("All due revisions completed", fontWeight = FontWeight.Bold)
                                Spacer(modifier = Modifier.height(6.dp))
                                Text("Come back at your next scheduled interval or add new cards in Add Card.")
                            }
                        }
                    } else {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "Topic: ${currentCard.topic}  |  Interval: ${currentCard.intervalDays}d",
                                    style = MaterialTheme.typography.labelLarge
                                )
                                Text(
                                    text = currentCard.question,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )

                                if (currentCard.isMcq) {
                                    val options = listOfNotNull(
                                        currentCard.answerOrOptionA,
                                        currentCard.optionB,
                                        currentCard.optionC,
                                        currentCard.optionD
                                    )
                                    options.forEachIndexed { idx, opt ->
                                        val isPicked = selectedMcqOption == idx
                                        OutlinedButton(
                                            onClick = {
                                                selectedMcqOption = idx
                                                showAnswer = true
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = if (isPicked) "-> $opt" else opt,
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                    }
                                    if (showAnswer) {
                                        val isRight = selectedMcqOption == currentCard.correctIndex
                                        Text(
                                            text = if (isRight) "Correct answer" else "Incorrect -> ${options[currentCard.correctIndex]}",
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(currentCard.explanation)
                                        Button(
                                            onClick = {
                                                applyRating(
                                                    currentCard,
                                                    if (isRight) Rating.GOOD else Rating.AGAIN,
                                                    isRight
                                                )
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text("Schedule Next")
                                        }
                                    }
                                } else {
                                    if (!showAnswer) {
                                        Button(
                                            onClick = { showAnswer = true },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text("Show Answer")
                                        }
                                    } else {
                                        HorizontalDivider()
                                        Text(
                                            text = currentCard.answerOrOptionA,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Text(
                                            text = "Note: ${currentCard.explanation}",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Rating.entries.forEach { r ->
                                                Button(
                                                    onClick = { applyRating(currentCard, r) },
                                                    modifier = Modifier.weight(1f),
                                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                                                ) {
                                                    Text(r.label, maxLines = 1)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            1 -> {
                Column(
                    modifier = Modifier
                        .padding(padding)
                        .padding(16.dp)
                        .fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Create Flashcard", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = newTopic,
                        onValueChange = { newTopic = it },
                        label = { Text("Topic / Subject") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newQuestion,
                        onValueChange = { newQuestion = it },
                        label = { Text("Question / Prompt") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newAnswer,
                        onValueChange = { newAnswer = it },
                        label = { Text("Answer") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newExplanation,
                        onValueChange = { newExplanation = it },
                        label = { Text("Key Explanation (optional)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            if (newQuestion.isNotBlank() && newAnswer.isNotBlank()) {
                                val nextId = (itemsList.maxOfOrNull { it.id } ?: 0) + 1
                                updateAndSave(
                                    itemsList + StudyItem(
                                        id = nextId,
                                        topic = newTopic.ifBlank { "General Revision" },
                                        question = newQuestion.trim(),
                                        answerOrOptionA = newAnswer.trim(),
                                        explanation = newExplanation.ifBlank { "Active recall card added by user." }
                                    )
                                )
                                newQuestion = ""
                                newAnswer = ""
                                newExplanation = ""
                                selectedTab = 0
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Save & Schedule Card")
                    }
                }
            }

            else -> {
                LazyColumn(
                    modifier = Modifier
                        .padding(padding)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(itemsList, key = { it.id }) { card ->
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(card.topic, fontWeight = FontWeight.Bold)
                                Text(card.question)
                                Text("Next interval: ${card.intervalDays}d", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
}
