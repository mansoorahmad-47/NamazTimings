package io.frontierlabs.namaz

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.frontierlabs.namaz.core.NameCatalog

@Composable
internal fun Shelf.Names(prophet:Boolean) {
    val c=LocalContext.current
    val names=remember(prophet) {
        c.assets.open(if(prophet) "prophet.tsv" else "asma.tsv").bufferedReader(Charsets.UTF_8).use {
            NameCatalog.parse(it.readLines())
        }
    }
    LazyColumn(verticalArrangement=Arrangement.spacedBy(8.dp),contentPadding=PaddingValues(bottom=22.dp)) {
        item {
            Text(if(prophet) l("A traditional collection of names and titles of Prophet Muhammad ﷺ. Lists vary.",
                "حضرت محمد ﷺ کے اسماء اور القاب کا روایتی مجموعہ۔ مختلف فہرستوں میں فرق ہے۔")
                else l("The traditional list of 99 beautiful names. Scholarly enumerations vary.",
                    "اسمائے حسنیٰ کی روایتی فہرست۔ مختلف علمی فہرستوں میں فرق ہے۔"),fontSize=13.sp,color=MUTED)
        }
        itemsIndexed(names) {i,row->
            Panel(Modifier.fillMaxWidth(),stroke=STROKE) {
                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                    Text("${i+1}. "+row.latin,fontWeight=FontWeight.Bold,fontFamily=Sans)
                    Script(row.arabic,arabic=true)
                    Script(row.urdu,urdu=true)
                    Text(row.english,fontSize=13.sp,color=MUTED,fontFamily=Sans)
                }
            }
        }
    }
}
