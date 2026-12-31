package lab.pocket

import kotlin.math.*
import java.io.*

enum class Probe(val title:String, val unit:String, val type:Int, val axes:Int=1) {
    ACC("Акселерометр","м/с²",1,3),
    GYRO("Гироскоп","рад/с",4,3),
    MAG("Магнитометр","мкТл",2,3),
    LIGHT("Освещённость","лк",5),
    PRESS("Барометр","Па",6),
    SOUND("Частота звука","Гц",-1);
    fun values(raw:FloatArray) = FloatArray(axes){raw[it] * if(this==PRESS) 100f else 1f}
}
data class Point(val us:Long,val v:FloatArray)
class Stats {
    var count=0
    var mean=0.0
    var low=Double.POSITIVE_INFINITY
    var high=Double.NEGATIVE_INFINITY
    private var m2=0.0
    fun add(x:Double){
        low=min(low,x)
        high=max(high,x)
        val d=x-mean
        mean+=d/++count
        m2+=d*(x-mean)
    }
    val sd get()=if(count>1) sqrt(m2/(count-1)) else Double.NaN
    val error get()=sd/sqrt(count.toDouble())
}
class Run(val probe:Probe,val hz:Int,val start:Long){
    val points=ArrayList<Point>()
    val stats=Array(probe.axes){Stats()}
    fun add(p:Point){
        require(p.us>=0 && p.v.size==probe.axes && p.v.all{it.isFinite()})
        points.add(p)
        p.v.forEachIndexed{i,x->stats[i].add(x.toDouble())}
    }
    fun write(out:OutputStream){
        out.bufferedWriter().use{w->
            val cols=if(probe.axes==3) listOf("X","Y","Z") else listOf("value")
            w.appendLine("time_s,"+cols.joinToString(","){it+"_"+probe.unit}+",probe,requested_Hz,start_unix_ms")
            for(p in points) w.appendLine("${p.us/1000000.0},${p.v.joinToString(",")},$probe,$hz,$start")
        }
    }
    companion object {
        fun read(file:File):Run = file.bufferedReader().use{r->
            r.readLine()
            var run:Run?=null
            r.forEachLine{line->
                val a=line.split(',')
                val k=a.size-3
                val s=run ?: Run(Probe.valueOf(a[k]),a[k+1].toInt(),a[k+2].toLong()).also{run=it}
                s.add(Point((a[0].toDouble()*1e6).roundToLong(),FloatArray(k-1){a[it+1].toFloat()}))
            }
            requireNotNull(run)
        }
    }
}

// Hann window, radix-2 FFT. Return null if no peak stands out.
class Analyzer(val n:Int=4096,val rate:Int=44100){
    val spectrum=FloatArray(160)
    private val re=DoubleArray(n)
    private val im=DoubleArray(n)
    private val win=DoubleArray(n){.5-.5*cos(2*PI*it/n)}
    fun peak(samples:ShortArray):Float? {
        val dc=samples.average()
        var j=0
        for(i in 0 until n){
            re[j]=(samples[i]-dc)*win[i]
            im[j]=0.0
            var bit=n/2
            while(bit>0 && j and bit != 0){j=j xor bit;bit=bit shr 1}
            j=j xor bit
        }
        var m=2
        while(m<=n){
            for(k in 0 until m/2){
                val c=cos(2*PI*k/m)
                val s=-sin(2*PI*k/m)
                for(a in k until n step m){
                    val b=a+m/2
                    val x=c*re[b]-s*im[b]
                    val y=s*re[b]+c*im[b]
                    re[b]=re[a]-x
                    im[b]=im[a]-y
                    re[a]+=x
                    im[a]+=y
                }
            }
            m*=2
        }
        spectrum.fill(0f)
        var best=5
        var energy=0.0
        for(i in 1 until n/2){
            re[i]=hypot(re[i],im[i])
            if(i in 5..1857){
                energy+=re[i]*re[i]
                if(re[i]>re[best]) best=i
            }
            val b=i*spectrum.size/(n/2)
            spectrum[b]=max(spectrum[b],re[i].toFloat())
        }
        val top=spectrum.maxOrNull()!!.coerceAtLeast(1f)
        for(i in spectrum.indices) spectrum[i]=(spectrum[i]/top)
        if(re[best]<n*4 || re[best]*re[best]<energy*.12) return null
        fun logAt(i:Int)=ln(max(1e-10,re[i]))
        val l=logAt(best-1)
        val h=logAt(best+1)
        val shift=(l-h)*.5/(l+h-2*logAt(best))
        return ((best+shift.coerceIn(-.5,.5))*rate/n).toFloat().takeIf{it.isFinite()}
    }
}
