package io.frontierlabs.namaz.core

import java.time.Instant
import java.time.ZoneId

/** A reading day lasts 24 elapsed hours from the first recorded ayah. */
data class ReadingGoal(
    val goal:Int=0, val start:Long=0L, val unlock:Long=0L,
    val nextGoal:Int=0, val previous:Int=0, val read:Set<Int> = emptySet()
) {
    companion object {
        const val HOUR=3600000L
        const val DAY=24*HOUR
    }
    val complete get() = goal>0 && read.size>=goal
    val streak get() = previous+if(complete) 1 else 0
    val deadline get() = start+DAY
    fun current(now:Long):ReadingGoal {
        if(start==0L || now<deadline) return this
        if(!complete || now>=deadline+DAY) return ReadingGoal(if(nextGoal>0) nextGoal else goal)
        return copy(start=deadline,goal=if(nextGoal>0) nextGoal else goal,nextGoal=0,previous=streak,read=emptySet())
    }
    fun locked(now:Long)=current(now).let { now<it.unlock }
    private fun month(now:Long,zone:ZoneId) =
        Instant.ofEpochMilli(now).atZone(zone).plusMonths(1).toInstant().toEpochMilli()
    fun choose(value:Int,now:Long,zone:ZoneId):ReadingGoal {
        require(value in 1..QuranReading.LAST && !locked(now))
        val today=current(now)
        if(today.start==0L) return ReadingGoal(value,unlock=month(now,zone))
        // Preserve a completed day if renewing the goal after a month.
        return if(today.complete) today.copy(unlock=month(now,zone),nextGoal=value)
        else today.copy(goal=value,unlock=month(now,zone))
    }
    fun record(ids:Iterable<Int>,now:Long,zone:ZoneId):ReadingGoal {
        val today=current(now)
        if(goal==0 || today.complete) return today
        val add=ids.filter {it in 1..QuranReading.LAST}
        if(add.isEmpty()) return today
        val day=if(today.start==0L) today.copy(start=now,unlock=month(now,zone)) else today
        return day.copy(read=(day.read+add).take(day.goal).toSet())
    }
    fun reminders(now:Long):List<Long> {
        val today=current(now)
        if(today.start==0L) return emptyList()
        val base=if(today.complete) today.deadline else today.start
        return listOf(base+16*HOUR,base+23*HOUR).filter { it>now }
    }
}
