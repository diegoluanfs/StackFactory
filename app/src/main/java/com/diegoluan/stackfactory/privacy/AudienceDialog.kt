package com.diegoluan.stackfactory.privacy

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.LocalDate

/** Neutral prompt: no preferred date, age threshold, incentives or DOB persistence. */
@Composable
internal fun AudienceDialog(onResult: (AudienceBand) -> Unit) {
    var day by remember { mutableStateOf("") }
    var month by remember { mutableStateOf("") }
    var year by remember { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { onResult(AudienceBand.UNKNOWN) },
        title = { Text("Informação de idade") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Informe sua data de nascimento para adequar as preferências de privacidade. Apenas a faixa etária será salva neste aparelho.")
                OutlinedTextField(day, { day = it.filter(Char::isDigit).take(2); invalid = false },
                    label = { Text("Dia") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(month, { month = it.filter(Char::isDigit).take(2); invalid = false },
                    label = { Text("Mês") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(year, { year = it.filter(Char::isDigit).take(4); invalid = false },
                    label = { Text("Ano") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                if (invalid) Text("Confira a data informada.")
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val band = AudiencePolicy.classify(day, month, year, LocalDate.now())
                if (band == null) invalid = true else onResult(band)
            }) { Text("Continuar") }
        },
        dismissButton = { TextButton(onClick = { onResult(AudienceBand.UNKNOWN) }) { Text("Prefiro não informar") } }
    )
}
