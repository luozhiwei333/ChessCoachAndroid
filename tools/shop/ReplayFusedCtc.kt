package com.paddle.ocr.postprocess

import com.sun.management.ThreadMXBean
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.lang.management.ManagementFactory
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ceil
import kotlin.random.Random

/** Offline-only old-vs-fused exact playback. Does not change production decoder. */
private val allocation = ManagementFactory.getThreadMXBean() as ThreadMXBean
@Volatile private var sink = 0

private fun assertParity(
    input: FloatArray, shape: LongArray, dictionary: List<String>,
): Int {
    val old = CTCDecoder.decode(input,shape,dictionary)
    val candidate = OfflineFusedCtcDecoder.decode(input,shape,dictionary)
    check(old.size == candidate.size)
    for (i in old.indices) {
        check(old[i].first == candidate[i].first) { "CTC text mismatch" }
        check(old[i].second.toRawBits() == candidate[i].second.toRawBits()) { "CTC confidence bits mismatch" }
        for (gate in listOf(.85f,.90f)) check((old[i].second in gate..1f) == (candidate[i].second in gate..1f))
    }
    return old.size
}

private fun assertExceptionParity(input: FloatArray, shape: LongArray, dictionary: List<String>) {
    val old = runCatching { CTCDecoder.decode(input,shape,dictionary) }
    val candidate = runCatching { OfflineFusedCtcDecoder.decode(input,shape,dictionary) }
    check(old.exceptionOrNull()?.javaClass == candidate.exceptionOrNull()?.javaClass)
    if (old.isSuccess) assertParity(input,shape,dictionary)
}

private fun edgeChecks() {
    val values = floatArrayOf(
        Float.NEGATIVE_INFINITY, -1f, -0f, 0f, .85f, .9f, 1f,
        Float.POSITIVE_INFINITY, Float.fromBits(0x7fc12345), Float.fromBits(0x7f812345),
    )
    var cases = 0
    var lines = 0
    // Every 3-class row combination, repeated and separated by blank, then
    // reversed; try short/empty dictionaries and empty/multicodepoint symbols.
    for (a in values) for (b in values) for (c in values) {
        val row = floatArrayOf(a,b,c)
        for (dict in listOf(emptyList(), listOf("A"), listOf("", "汉🛅"))) {
            for (second in listOf(row,floatArrayOf(1f,0f,0f))) {
                val data = row + second + row + floatArrayOf(c,b,a)
                lines += assertParity(data,longArrayOf(1,4,3),dict)
                cases++
            }
        }
    }
    val rng=Random(20270101)
    repeat(6000) {
        val b=rng.nextInt(1,5)
        val t=rng.nextInt(0,41)
        val c=rng.nextInt(1,61)
        val dict=List(rng.nextInt(0,c+2)){ if(it%5==0) "" else "ch$it" }
        val data=FloatArray(b*t*c) {
            if (rng.nextInt(5)==0) Float.fromBits(rng.nextInt()) else values[rng.nextInt(values.size)]
        }
        lines += assertParity(data,longArrayOf(b.toLong(),t.toLong(),c.toLong()),dict)
        cases++
    }
    // Preserve representative malformed shape/short-output failure types, not
    // resource-exhaustion behavior for absurd allocation sizes.
    val malformed = listOf(
        floatArrayOf() to longArrayOf(1,-1,2),
        floatArrayOf() to longArrayOf(0,-1,2),
        floatArrayOf() to longArrayOf(-1,4,2),
        floatArrayOf(1f) to longArrayOf(1,2,2),
        floatArrayOf() to longArrayOf(1,1),
        floatArrayOf(1f) to longArrayOf(1,1,0),
        floatArrayOf() to longArrayOf(1,0,2),
        floatArrayOf() to longArrayOf(1,1,2),
    )
    malformed.forEach { (a,shape) -> assertExceptionParity(a,shape,listOf("A")); cases++ }
    println("FUSED_CTC_EDGES cases=$cases valid_lines=$lines bit_parity=true")
}

private fun allocated(): Long = if (allocation.isThreadAllocatedMemorySupported)
    allocation.getThreadAllocatedBytes(Thread.currentThread().id) else -1L

private fun timed(
    mode: Int, data: FloatArray, shape: LongArray, dictionary: List<String>, iterations: Int,
): LongArray {
    val a=allocated()
    val t=System.nanoTime()
    repeat(iterations) {
        val result = if(mode==0) CTCDecoder.decode(data,shape,dictionary)
            else OfflineFusedCtcDecoder.decode(data,shape,dictionary)
        val line = result.last()
        sink = sink xor line.first.hashCode() xor line.second.toRawBits()
    }
    return longArrayOf((System.nanoTime()-t)/iterations,(allocated()-a)/iterations)
}
private fun median(a: LongArray):Long = a.sortedArray()[a.size/2]
private fun p90(a: LongArray):Long = a.sortedArray()[minOf(a.size-1,ceil(a.size*.9).toInt()-1)]

private fun benchmark() {
    if (allocation.isThreadAllocatedMemorySupported && !allocation.isThreadAllocatedMemoryEnabled)
        allocation.isThreadAllocatedMemoryEnabled=true
    val classes=18710
    val dictionary=List(classes-1){"ch$it"}
    val rng=Random(908)
    // Warm the same million-class scan, then alternate order for each shape.
    val warm=FloatArray(16*classes){rng.nextFloat()}
    for(i in 0..39){timed(0,warm,longArrayOf(1,16,classes.toLong()),dictionary,1);timed(1,warm,longArrayOf(1,16,classes.toLong()),dictionary,1)}
    for(b in listOf(1,2,4)) for(t in listOf(4,16,40,128,400)) {
        val count=b*t*classes
        val data=FloatArray(count){rng.nextFloat()*.02f}
        for(i in 0 until b*t) {
            val k=if(i%5==0) 0 else (i/3+1)%classes
            data[i*classes+k]=if(i%2==0) .85f else .90f
        }
        val shape=longArrayOf(b.toLong(),t.toLong(),classes.toLong())
        assertParity(data,shape,dictionary)
        for(i in 0..5){timed(0,data,shape,dictionary,1);timed(1,data,shape,dictionary,1)}
        val iters=maxOf(1, minOf(20, 600_000/count))
        val n=21
        val times=Array(2){LongArray(n)}
        val allocs=Array(2){LongArray(n)}
        repeat(n){ trial ->
            for(k in 0..1){
                val mode=(trial+k)%2
                val r=timed(mode,data,shape,dictionary,iters)
                times[mode][trial]=r[0];allocs[mode][trial]=r[1]
            }
        }
        println("FUSED_CTC_BENCH batch=$b steps=$t classes=$classes iterations=$iters old_median_ns=${median(times[0])} fused_median_ns=${median(times[1])} old_p90_ns=${p90(times[0])} fused_p90_ns=${p90(times[1])} old_alloc_bytes=${median(allocs[0])} fused_alloc_bytes=${median(allocs[1])}")
    }
}

/** Read the exact dense FP32 tensor bits over stdin, no serialized files or raw output. */
private fun streamReplay() {
    val input=DataInputStream(BufferedInputStream(System.`in`))
    val count=input.readInt()
    check(count==18709)
    val dictionary=List(count){
        val size=input.readInt()
        check(size in 0..1024)
        val bytes=ByteArray(size)
        input.readFully(bytes)
        String(bytes,Charsets.UTF_8)
    }
    data class Stats(var batches:Int=0,var lines:Int=0,var steps:Long=0,var values:Long=0)
    val stats=linkedMapOf<Int,Stats>()
    var scratch=ByteArray(0)
    while(true) {
        val width=input.readInt()
        if(width==0) break
        check(width==1280 || width==1600)
        val b=input.readInt();val t=input.readInt();val c=input.readInt()
        check(b in 1..4 && t in 1..4000 && c==18710)
        val size=b*t*c
        check(size>0 && size<=40_000_000)
        val data=FloatArray(size)
        if(scratch.size<size*4) scratch=ByteArray(size*4)
        input.readFully(scratch,0,size*4)
        ByteBuffer.wrap(scratch,0,size*4).order(ByteOrder.BIG_ENDIAN).asFloatBuffer().get(data)
        val lines=assertParity(data,longArrayOf(b.toLong(),t.toLong(),c.toLong()),dictionary)
        val s=stats.getOrPut(width){Stats()}
        s.batches++;s.lines+=lines;s.steps+=b.toLong()*t;s.values+=size
    }
    check(stats.keys==setOf(1280,1600))
    for((w,s) in stats) println("FUSED_CTC_REAL width=$w batches=${s.batches} lines=${s.lines} steps=${s.steps} dense_values=${s.values} bit_parity=true")
}

fun main(args:Array<String>) {
    if(args.contentEquals(arrayOf("--stream"))) streamReplay()
    else { edgeChecks(); benchmark() }
}
