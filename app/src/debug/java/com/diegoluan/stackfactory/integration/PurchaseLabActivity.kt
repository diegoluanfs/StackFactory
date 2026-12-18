package com.diegoluan.stackfactory.integration

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.diegoluan.lumis.PurchaseLabLedger
import com.diegoluan.lumis.PurchaseProof
import com.diegoluan.lumis.PurchasePolicy

/** Debug-only. No BillingClient, Firebase, real player IDs or persistent storage. */
class PurchaseLabActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                val owner = "test-account-a"
                val sku = "lab_crown"
                val proof = remember { PurchaseProof(listOf(sku), "lab-token-1", true, owner, 1) }
                var ledger by remember {
                    mutableStateOf(PurchaseLabLedger(PurchasePolicy.catalog(
                        listOf(mapOf("sku" to sku, "item" to "lab_golden_crown"))
                    )))
                }
                var owned by remember { mutableStateOf(emptySet<String>()) }
                var result by remember { mutableStateOf("Nenhuma transação") }
                fun refresh(message: String) {
                    owned = ledger.owned(owner)
                    result = message
                }
                Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Laboratório Lumis", style = MaterialTheme.typography.headlineSmall)
                    Text("SIMULAÇÃO LOCAL • sem cobrança • sem alteração de saldo ou avatar real")
                    Text("Produto permanente: Coroa de laboratório")
                    Text("Itens de teste: " + (owned.joinToString().ifEmpty { "nenhum" }))
                    Text("Resultado: $result")
                    Button(onClick = { refresh(ledger.apply(proof, owner).name) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Simular compra aprovada / duplicada")
                    }
                    Button(onClick = { refresh(ledger.apply(proof.copy(purchased = false), owner).name) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Simular pagamento pendente")
                    }
                    Button(onClick = { refresh("CANCELLED • nenhum item concedido") }, modifier = Modifier.fillMaxWidth()) {
                        Text("Simular cancelamento")
                    }
                    Button(onClick = { refresh(ledger.apply(proof.copy(accountId = "test-account-b"), owner).name) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Simular UID incompatível")
                    }
                    Button(onClick = { refresh(ledger.restore(listOf(proof, proof), owner).joinToString()) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Restaurar compra / deduplicar")
                    }
                    Button(onClick = {
                        refresh(ledger.restore(listOf(proof, proof.copy(quantity = 2)), owner)
                            .joinToString().ifEmpty { "REJECTED • conflito" })
                    }, modifier = Modifier.fillMaxWidth()) { Text("Restaurar registros conflitantes") }
                    Button(onClick = {
                        ledger = PurchaseLabLedger(mapOf(sku to "lab_golden_crown"))
                        refresh("Lab reiniciado")
                    }, modifier = Modifier.fillMaxWidth()) { Text("Reiniciar simulação") }
                    Button(onClick = { finish() }, modifier = Modifier.fillMaxWidth()) { Text("Voltar") }
                }
            }
        }
    }
}
