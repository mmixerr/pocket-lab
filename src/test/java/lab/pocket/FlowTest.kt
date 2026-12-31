package lab.pocket

import android.app.Activity
import android.content.*
import android.hardware.*
import android.net.Uri
import android.os.*
import android.view.*
import android.widget.TextView
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.*
import java.io.ByteArrayOutputStream
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
class FlowTest {
    private val controller=Robolectric.buildActivity(MainActivity::class.java)
    private val app=controller.get()
    private val main=shadowOf(Looper.getMainLooper())
    private fun find(s:String,v:View=app.window.decorView):TextView?{
        if(v is TextView && v.text.startsWith(s))return v
        if(v is ViewGroup) for(i in 0 until v.childCount)find(s,v.getChildAt(i))?.let{return it}
        return null
    }
    private fun tap(s:String){
        var v:View=checkNotNull(find(s)){s}
        while(!v.isClickable)v=v.parent as View
        assertTrue(v.performClick())
    }
    private fun awaitUi(predicate:()->Boolean){
        repeat(200){main.idle();if(predicate())return;Thread.sleep(10)}
        fail("UI timeout")
    }
    @Test fun experiment(){
        val context=RuntimeEnvironment.getApplication()
        val manager=shadowOf(context.getSystemService(Context.SENSOR_SERVICE) as SensorManager)
        val sensor=ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER)
        manager.addSensor(sensor)
        controller.setup()
        assertNotNull(find("Недоступно"))
        tap("Акселерометр")
        assertTrue(manager.hasListener(app))
        tap("Начать запись")
        for(i in 1..3){
            main.idleFor(Duration.ofMillis(70))
            val event=ShadowSensorManager.createSensorEvent(3)
            event.sensor=sensor
            event.timestamp=SystemClock.elapsedRealtimeNanos()
            event.values[0]=i.toFloat()
            manager.sendSensorEventToListeners(event)
        }
        tap("Остановить")
        awaitUi{find("Экспорт CSV")!=null}
        assertFalse(manager.hasListener(app))
        assertNotNull(find("3 отсч."))
        tap("Экспорт CSV")
        val picker=shadowOf(app).nextStartedActivityForResult
        assertEquals(Intent.ACTION_CREATE_DOCUMENT,picker.intent.action)
        val uri=Uri.parse("content://test/experiment.csv")
        val stream=ByteArrayOutputStream()
        shadowOf(app.contentResolver).registerOutputStream(uri,stream)
        shadowOf(app).receiveResult(picker.intent,Activity.RESULT_OK,Intent().setData(uri))
        awaitUi{stream.size()>0}
        assertTrue(stream.toString("UTF-8").contains(",3.0,0.0,0.0,ACC,20,"))
        tap("Журнал")
        tap("Акселерометр")
        awaitUi{find("Ошибка среднего")!=null}
        tap("Повторить опыт")
        controller.pause()
        assertFalse(manager.hasListener(app))
    }
    @Test fun timerAndPause(){
        val context=RuntimeEnvironment.getApplication()
        val manager=shadowOf(context.getSystemService(Context.SENSOR_SERVICE) as SensorManager)
        val sensor=ShadowSensor.newInstance(Sensor.TYPE_LIGHT)
        manager.addSensor(sensor)
        controller.setup()
        tap("Освещённость")
        tap("Без таймера")
        val list=ShadowAlertDialog.getLatestAlertDialog().listView
        list.performItemClick(null,1,1)
        assertNotNull(find("5 с"))
        fun one(){
            tap("Начать запись")
            val e=ShadowSensorManager.createSensorEvent(1)
            e.sensor=sensor
            e.values[0]=300f
            e.timestamp=SystemClock.elapsedRealtimeNanos()
            manager.sendSensorEventToListeners(e)
        }
        one()
        main.idleFor(Duration.ofSeconds(5))
        awaitUi{find("1 отсч.")!=null}
        assertFalse(manager.hasListener(app))
        tap("Повторить опыт")
        one()
        controller.pause()
        assertFalse(manager.hasListener(app))
        awaitUi{find("Экспорт CSV")!=null}
    }
    @Test fun microphoneRequiresTap(){
        val context=RuntimeEnvironment.getApplication()
        shadowOf(context.packageManager).setSystemFeature(android.content.pm.PackageManager.FEATURE_MICROPHONE,true)
        controller.setup()
        tap("Частота звука")
        assertNull(shadowOf(app).lastRequestedPermission)
        tap("Включить микрофон")
        assertEquals(android.Manifest.permission.RECORD_AUDIO,shadowOf(app).lastRequestedPermission.requestedPermissions.single())
    }
}
