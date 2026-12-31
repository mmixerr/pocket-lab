package lab.pocket
import org.junit.Test
import org.junit.Assert.*
import kotlin.math.*
import java.io.File
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.junit.runner.RunWith

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
class CoreTest {
    @Test fun physical(){
        val r=Run(Probe.ACC,20,1234)
        for(i in 1..3) r.add(Point(i*50000L,floatArrayOf(i.toFloat(),-1f,9.81f)))
        val f=File.createTempFile("lab",".csv")
        r.write(f.outputStream())
        val t=Run.read(f)
        f.delete()
        assertEquals(150000L,t.points.last().us)
        assertEquals(2.0,t.stats[0].mean,1e-8)
        assertEquals(1.0,t.stats[0].sd,1e-8)
        assertEquals(1/sqrt(3.0),t.stats[0].error,1e-8)
        assertEquals(101325f,Probe.PRESS.values(floatArrayOf(1013.25f))[0],0.01f)
    }
    @Test fun sound(){
        val a=Analyzer()
        assertNull(a.peak(ShortArray(a.n)))
        for(hz in listOf(110,440,1000,5000)) assertEquals(hz.toFloat(),a.peak(ShortArray(a.n){(10000*sin(2*PI*it*hz/a.rate)).toInt().toShort()})!!,0.5f)
    }
}
