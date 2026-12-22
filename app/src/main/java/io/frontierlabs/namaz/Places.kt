package io.frontierlabs.namaz

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import io.frontierlabs.namaz.core.*
import java.io.File
import java.time.ZoneId
import java.util.Locale
import java.util.zip.GZIPInputStream

internal object Places {
    data class Country(val code:String,val label:String,val english:String,val first:Int,val last:Int)
    fun countries(c:Context,lang:Lang):List<Country> {
        var start=1
        return c.assets.open("countries.tsv").bufferedReader().useLines { rows ->
            rows.map {
                val (code,name,count)=it.split('\t')
                val first=start
                start+=count.toInt()
                val local=Locale("",code).getDisplayCountry(Locale(lang.code))
                Country(code,if(local==code) name else local,name,first,start-1)
            }.sortedBy { if(it.code=="PK") "" else it.label }.toList()
        }
    }
    private var database:SQLiteDatabase?=null
    @Synchronized private fun open(c:Context):SQLiteDatabase {
        database?.let {return it}
        val dest=File(c.noBackupFilesDir,"places-v1.db")
        if(!dest.exists()) {
            val tmp=File(c.noBackupFilesDir,"places.tmp")
            try {
                GZIPInputStream(c.assets.open("places.pack"),65536).use { input ->
                    tmp.outputStream().use {input.copyTo(it,65536)}
                }
                check(tmp.renameTo(dest))
            } finally { tmp.delete() }
        }
        return SQLiteDatabase.openDatabase(dest.path,null,SQLiteDatabase.OPEN_READONLY).also {database=it}
    }
    private fun Cursor.city():City {
        val name=getString(1)
        val zone=if(getString(0)=="PK") "Asia/Karachi" else getString(5)
        // Older Android time zone databases use the earlier spellings.
        val id=if(zone in zoneIds) zone else when(zone) {
            "Europe/Kyiv" -> "Europe/Kiev"
            "America/Ciudad_Juarez" -> "America/Denver"
            "America/Coyhaique" -> "America/Punta_Arenas"
            "Asia/Qostanay" -> "Asia/Almaty"
            "Pacific/Kanton" -> "Pacific/Enderbury"
            else -> zone
        }
        return City(name,getString(2),getDouble(3),getDouble(4),country=getString(0),zoneName=id,alias=getString(6).orEmpty())
    }
    private val zoneIds by lazy { ZoneId.getAvailableZoneIds() }
    private val regions by lazy { mutableMapOf<String,Country>() }
    @Synchronized private fun region(c:Context,cc:String):Country {
        if(regions.isEmpty()) countries(c,Lang.EN).associateByTo(regions){it.code}
        return regions.getValue(cc)
    }
    fun search(c:Context,cc:String,query:String,lang:Lang,limit:Int=300):List<City> {
        val country=region(c,cc)
        val q=query.trim()
        val sql="SELECT * FROM places WHERE rowid BETWEEN ? AND ? AND (instr(lower(name),lower(?))>0 OR instr(alias,?)>0 OR instr(lower(region),lower(?))>0) LIMIT $limit"
        val rows=open(c).rawQuery(sql,arrayOf(country.first.toString(),country.last.toString(),q,q,q))
            .use { cursor -> buildList { while(cursor.moveToNext()) add(cursor.city()) } }
        val local=if(cc=="PK" && lang.rtl && q.isNotEmpty()) Cities.all.filter { Strings.cityName(lang,it.name).contains(q) } else emptyList()
        return (local+rows).distinct().sortedBy { if(it.name.equals(q,true)) 0 else if(it.name.startsWith(q,true)) 1 else 2 }
    }
    fun nearest(c:Context,lat:Double,lon:Double):Pair<City,Double> {
        var best=Cities.nearest(lat,lon)
        open(c).rawQuery("SELECT * FROM places WHERE lat BETWEEN ? AND ? AND lon BETWEEN ? AND ?",
            arrayOf((lat-1).toString(),(lat+1).toString(),(lon-5).toString(),(lon+5).toString())).use { rows ->
            while(rows.moveToNext()) {
                val city=rows.city()
                val d=Cities.distanceKm(lat,lon,city)
                if(d<best.second) best=city to d
            }
        }
        return best
    }
}
