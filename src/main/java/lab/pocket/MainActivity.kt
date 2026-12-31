@file:Suppress("DEPRECATION")
package lab.pocket

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.hardware.*
import android.media.*
import android.os.*
import android.view.*
import android.widget.*
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.Executors
import kotlin.concurrent.thread

class MainActivity: Activity(),SensorEventListener {
    private val sm by lazy {getSystemService(SENSOR_SERVICE) as SensorManager}
    private val handler=Handler(Looper.getMainLooper())
    private var foreground=false
    private var screen="home"
    private var probe=Probe.ACC
    private var hz=20
    private var duration=0
    private var active:Run?=null
    private var zero=0L
    private var last=-1L
    private var next=0L
    private var sensor:Sensor?=null
    private var preview=ArrayList<Point>()
    private lateinit var body:LinearLayout
    private lateinit var plot:Plot
    private lateinit var spectrum:Plot
    private lateinit var reading:TextView
    private lateinit var status:TextView
    private lateinit var action:TextView
    private lateinit var options:LinearLayout
    private var selected:File?=null
    private var waiting=false
    @Volatile private var audioToken=0
    private val dir get()=File(filesDir,"runs").apply{mkdirs()}
    private fun dp(i:Int)=(i*resources.displayMetrics.density+.5f).toInt()
    private fun bg(c:Int)=GradientDrawable().apply{setColor(c);cornerRadius=dp(18).toFloat()}
    private fun LinearLayout.put(v:View,h:Int=-2,weight:Float=0f){
        addView(v,LinearLayout.LayoutParams(if(weight==0f)-1 else 0,if(h>0)dp(h) else h,weight).apply{
            if(orientation==LinearLayout.VERTICAL) bottomMargin=dp(10) else marginEnd=dp(5)
        })
    }
    private fun LinearLayout.box(row:Boolean=false,card:Boolean=false):LinearLayout{
        val l=LinearLayout(this@MainActivity)
        l.orientation=if(row) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        if(card){
            l.background=bg(panel)
            l.setPadding(dp(15),dp(15),dp(15),dp(5))
        }
        put(l)
        return l
    }
    private fun LinearLayout.label(s:String,size:Int=15,c:Int=white,bold:Boolean=false,weight:Float=0f):TextView{
        val t=TextView(this@MainActivity).apply{
            text=s;textSize=size.toFloat();setTextColor(c)
            if(bold) typeface=Typeface.DEFAULT_BOLD
        }
        put(t,weight=weight)
        return t
    }
    private fun LinearLayout.btn(s:String,primary:Boolean=false,f:()->Unit):TextView{
        val t=label(s,if(orientation==LinearLayout.HORIZONTAL)14 else 17,if(primary)dark else white,true,if(orientation==LinearLayout.HORIZONTAL)1f else 0f)
        t.background=bg(if(primary)mint else 0xff23354c.toInt())
        t.gravity=Gravity.CENTER
        t.minHeight=dp(49)
        t.setPadding(dp(6),dp(8),dp(6),dp(8))
        t.isFocusable=true
        t.setOnClickListener{f()}
        return t
    }
    private fun note(s:String)=Toast.makeText(this,s,Toast.LENGTH_LONG).show()
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        window.statusBarColor=dark
        window.navigationBarColor=dark
        selected=state?.getString("file")?.let{File(dir,it)}
        home()
    }
    override fun onSaveInstanceState(out:Bundle){
        out.putString("file",selected?.name)
        super.onSaveInstanceState(out)
    }
    private fun page(id:String,title:String){
        detach()
        screen=id
        body=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL
            setPadding(dp(18),dp(18),dp(18),dp(24))
        }
        val scroll=ScrollView(this).apply{
            setBackgroundColor(dark)
            addView(body)
            if(Build.VERSION.SDK_INT>=30){
                window.setDecorFitsSystemWindows(false)
                setOnApplyWindowInsetsListener{v,ins->
                    val i=ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                    v.setPadding(i.left,i.top,i.right,i.bottom)
                    ins
                }
            }
        }
        setContentView(scroll)
        if(id!="home" && id!="saving") body.box(true).apply{
            btn("‹  Назад"){onBackPressed()}
            if(id!="history")btn("Журнал"){if(active!=null) stop() else history()}
        } else if(id=="home") body.label("●   КАРМАННАЯ ЛАБОРАТОРИЯ",12,mint,true)
        body.label(title,29,white,true)
    }
    private fun available(p:Probe)=if(p==Probe.SOUND)packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE) else sm.getDefaultSensor(p.type)!=null
    private fun home(){
        page("home","Pocket Lab")
        body.btn("Журнал измерений  →",true){history()}
        body.label("Выберите датчик",17,pale)
        val hints=listOf("Ускорение с учётом тяжести","Угловая скорость","Магнитная индукция","Свет на поверхности","Атмосферное давление","Микрофон · спектр и пик")
        for(p in Probe.entries){
            val ok=available(p)
            val card=body.box(card=true)
            card.box(true).apply{
                label(p.title,18,if(ok)white else pale,true,1f)
                val u=label(if(ok)p.unit else "Нет",15,if(ok)inks[p.ordinal%3] else pale,true,.38f)
                u.gravity=Gravity.END
            }
            card.label(if(ok)hints[p.ordinal] else "Недоступно на этом устройстве",14,pale)
            if(ok){
                card.isFocusable=true
                card.setOnClickListener{probe=p;live()}
            }
        }
        body.label("Данные остаются на телефоне. При сворачивании измерение останавливается.",14,pale)
    }
    private val sound get()=probe==Probe.SOUND
    private fun live(){
        page("live",probe.title)
        preview=ArrayList()
        val card=body.box(card=true)
        card.label(if(sound)"ПИК СПЕКТРА  ·  Гц" else "ПОСЛЕДНИЙ ОТСЧЁТ  ·  "+probe.unit,13,mint,true)
        reading=card.label("—",if(probe.axes==1)27 else 17,white,true)
        plot=Plot(this).also{it.points=preview;card.put(it,158)}
        if(probe.axes==3)card.legend()
        if(sound){
            spectrum=Plot(this).also{it.bars=FloatArray(160);card.put(it,85)}
        }
        status=body.label("",15,pale)
        action=body.btn(if(sound)"Включить микрофон" else "Начать запись",true){
            when{
                active!=null->stop()
                sound && checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED->{
                    waiting=true
                    requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO),7)
                }
                else->begin()
            }
        }
        options=body.box(true)
        if(!sound) options.btn("$hz Гц"){
            val choices=intArrayOf(1,5,10,20,50,100)
            AlertDialog.Builder(this).setTitle("Запрос к датчику").setItems(choices.map{"$it Гц"}.toTypedArray()){_,i->hz=choices[i];live()}.show()
        }
        options.btn(if(duration==0)"Без таймера" else "$duration с"){
            val choices=intArrayOf(0,5,10,30,60,120,300)
            AlertDialog.Builder(this).setTitle("Автостоп").setItems(choices.map{if(it==0)"Вручную" else "$it с"}.toTypedArray()){_,i->duration=choices[i];live()}.show()
        }
        body.label(if(sound)"Микрофон включается только по кнопке. Аудио не сохраняется и не передаётся. В журнал попадают только частоты выраженных пиков, примерно 10,8 окон/с. Шум и тишина могут не дать отсчётов." else "Частота — запрос. Реальные интервалы зависят от устройства. Некоторые датчики сообщают только об изменениях.",14,pale)
        body.label("Автосохранение при остановке, выходе или после 60 000 отсчётов.",14,pale)
        attach()
    }
    private fun LinearLayout.legend(){
        box(true).apply{
            for(i in 0..2)label("━━  "+"XYZ"[i],13,inks[i],true,1f)
        }
    }
    private fun now()=SystemClock.elapsedRealtimeNanos()
    private fun attach(){
        if(!foreground || screen!="live" || active!=null)return
        if(sound){
            status.text="Микрофон выключен"
            return
        }
        sm.unregisterListener(this)
        zero=now()
        last=-1;next=0
        preview.clear()
        plot.invalidate()
        reading.text="—"
        sensor=sm.getDefaultSensor(probe.type)
        val ok=runCatching{sensor?.let{sm.registerListener(this,it,1000000/hz)}==true}.getOrDefault(false)
        action.isEnabled=ok
        status.text=if(ok)"Просмотр · ждём данные" else "Не удалось подключить датчик"
    }
    private fun detach(){
        sm.unregisterListener(this)
        sensor=null
        audioToken++
        handler.removeCallbacks(tick)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
    override fun onResume(){
        super.onResume()
        foreground=true
        attach()
        if(waiting && screen=="live" && sound && checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED){
            waiting=false;begin()
        }
    }
    override fun onPause(){
        foreground=false
        if(active!=null)stop() else detach()
        super.onPause()
    }
    override fun onRequestPermissionsResult(code:Int,permissions:Array<out String>,results:IntArray){
        super.onRequestPermissionsResult(code,permissions,results)
        if(code!=7 || !waiting)return
        if(results.firstOrNull()!=PackageManager.PERMISSION_GRANTED){
            waiting=false
            note("Нет доступа к микрофону. Разрешить его можно в настройках приложения.")
        }else if(foreground && screen=="live" && sound){waiting=false;begin()}
    }
    private fun begin(){
        if(!foreground || active!=null)return
        zero=now()
        next=0;last=-1
        preview.clear()
        reading.text="—"
        plot.invalidate()
        active=Run(probe,if(sound)0 else hz,System.currentTimeMillis())
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        options.visibility=View.GONE
        action.text="Остановить и сохранить"
        action.background=bg(inks[1])
        if(sound)listen() else {
            // Request a fresh initial event for on-change sensors.
            sm.unregisterListener(this)
            if(!runCatching{sm.registerListener(this,sensor,1000000/hz)}.getOrDefault(false)){stop();return}
        }
        tick.run()
    }
    private val tick=object:Runnable{
        override fun run(){
            val r=active?:return
            val elapsed=(now()-zero)/1000000
            if(duration>0 && elapsed>=duration*1000){stop();return}
            val time=String.format(Locale.US,"%02d:%02d",elapsed/60000,elapsed/1000%60)
            status.text="●  $time"+(if(duration==0)"" else "  /  $duration с")+"    ·    ${r.points.size} отсч."
            handler.postDelayed(this,100)
        }
    }
    override fun onAccuracyChanged(s:Sensor?,accuracy:Int){}
    override fun onSensorChanged(e:SensorEvent){
        if(!foreground || e.sensor!=sensor || e.timestamp<zero)return
        val us=(e.timestamp-zero)/1000
        if(us<=last || us<next)return
        val v=probe.values(e.values)
        if(!v.all{it.isFinite()})return
        val period=1000000L/hz
        next=if(last<0 || us-next>period) us+period else next+period
        last=us
        accept(Point(us,v))
    }
    private var rendered=0L
    private fun accept(pt:Point){
        if(duration>0 && active!=null && pt.us>=duration*1000000L){stop();return}
        active?.add(pt)
        preview.add(pt)
        while(preview.size>1 && pt.us-preview.first().us>10000000)preview.removeAt(0)
        if(preview.size==1 || now()-rendered>=50000000){
            rendered=now()
            reading.text=pt.v.indices.joinToString("   "){(if(pt.v.size==1)"" else "XYZ"[it]+" ")+number(pt.v[it].toDouble())}
            if(active==null)status.text="Просмотр · без записи"
            plot.invalidate()
        }
        if(active?.points?.size==60000)stop()
    }
    private fun listen(){
        val token=++audioToken
        thread(name="Spectrum"){
            var mic:AudioRecord?=null
            try{
                val a=Analyzer()
                val mono=AudioFormat.CHANNEL_IN_MONO
                val pcm=AudioFormat.ENCODING_PCM_16BIT
                val size=AudioRecord.getMinBufferSize(a.rate,mono,pcm)
                check(size>0)
                val rec=AudioRecord(MediaRecorder.AudioSource.MIC,a.rate,mono,pcm,maxOf(size,a.n*4))
                mic=rec
                val buf=ShortArray(a.n)
                if(token!=audioToken)return@thread
                rec.startRecording()
                check(rec.recordingState==AudioRecord.RECORDSTATE_RECORDING)
                while(token==audioToken){
                    var offset=0
                    while(offset<buf.size && token==audioToken){
                        val read=rec.read(buf,offset,buf.size-offset,AudioRecord.READ_NON_BLOCKING)
                        check(read>=0)
                        if(read==0)Thread.sleep(8)
                        offset+=read
                    }
                    if(token!=audioToken)break
                    val stamp=now()
                    val peak=a.peak(buf)
                    val bars=a.spectrum.copyOf()
                    runOnUiThread{
                        if(token==audioToken && active!=null && foreground){
                            spectrum.bars=bars
                            spectrum.invalidate()
                            if(peak!=null)accept(Point((stamp-zero)/1000,floatArrayOf(peak)))
                            else reading.text="Нет явного пика"
                        }
                    }
                }
            }catch(e:Exception){
                runOnUiThread{if(token==audioToken){stop();note("Микрофон недоступен")}}
            }finally{mic?.release()}
        }
    }
    private fun date(ms:Long)=SimpleDateFormat("dd.MM.yyyy  ·  HH:mm:ss",Locale.US).format(Date(ms))
    private fun stop(){
        val r=active?:return
        active=null
        detach()
        if(r.points.isEmpty()){
            live()
            note("Нет отсчётов. Сеанс не сохранён.")
            return
        }
        save(r)
    }
    private fun save(r:Run){
        page("saving","Сохраняем…")
        val file=File(dir,"${r.start}_${r.probe}.csv")
        io.execute{
            val ok=runCatching{
                val tmp=File(dir,file.name+".tmp")
                r.write(tmp.outputStream())
                tmp.renameTo(file)
            }.getOrDefault(false)
            runOnUiThread{
                if(!isDestroyed && screen=="saving"){
                    if(ok)result(r,file)
                    else {
                        page("error","Ошибка сохранения")
                        body.label("Проверьте свободное место. При выходе данные пропадут.")
                        body.btn("Повторить",true){save(r)}
                    }
                }
            }
        }
    }
    private fun history(){
        page("history","Журнал")
        val files=dir.listFiles()?.filter{it.extension=="csv"}?.sortedByDescending{it.name}.orEmpty()
        if(files.isEmpty())body.label("Пока пусто. Запустите запись на экране датчика.",16,pale)
        files.forEach{file->
            val ts=file.name.substringBefore('_').toLongOrNull()?:return@forEach
            val p=Probe.entries.find{it.name==file.nameWithoutExtension.substringAfter('_')}?:return@forEach
            body.btn(p.title+"   ·   "+p.unit+"\n"+date(ts)){
                page("loading","Открываем…")
                io.execute{
                    val r=runCatching{Run.read(file)}.getOrNull()
                    runOnUiThread{
                        if(screen=="loading" && !isDestroyed){
                            if(r!=null)result(r,file) else {history();note("Не удалось прочитать файл")}
                        }
                    }
                }
            }
        }
    }
    private fun result(r:Run,file:File){
        page("result",r.probe.title)
        body.label("✓  Сохранено  ·  "+date(r.start),14,mint)
        val n=r.points.size
        val span=(r.points.last().us-r.points.first().us)/1e6
        body.label("$n отсч.  ·  между первым и последним ${number(span)} с"+if(span>0)"\nВ среднем ${number((n-1)/span)} отсч./с" else "",15,pale)
        body.btn("Экспорт CSV",true){
            selected=file
            try{
                startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply{
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type="text/csv"
                    putExtra(Intent.EXTRA_TITLE,"PocketLab_"+file.name)
                },9)
            }catch(e:ActivityNotFoundException){note("Нет приложения для выбора файла")}
        }
        val card=body.box(card=true)
        card.label("ВЕСЬ СЕАНС   ·   "+r.probe.unit,13,pale,true)
        card.put(Plot(this).apply{points=r.points;full=true},170)
        if(r.probe.axes==3)card.legend()
        r.stats.forEachIndexed{i,s->
            val box=body.box(card=true)
            box.label((if(r.stats.size>1)"Ось "+"XYZ"[i] else "Значения")+"  ·  "+r.probe.unit,17,inks[i],true)
            fun line(name:String,value:Double){
                box.box(true).apply{
                    label(name,15,pale,false,1.6f)
                    label(number(value),15,white,true,1f).gravity=Gravity.END
                }
            }
            line("Среднее",s.mean)
            line("Минимум",s.low)
            line("Максимум",s.high)
            line("Станд. отклонение",s.sd)
            line("Ошибка среднего",s.error)
        }
        body.label("Среднее по отсчётам без взвешивания по времени. Выборочное стандартное отклонение s показывает разброс. Ошибка среднего s/√n оценивает случайную неопределённость для независимых отсчётов. Близкие по времени отсчёты могут быть связаны, а смещение датчика здесь не учтено. Для обеих оценок нужны хотя бы два значения.",14,pale)
        body.btn("Повторить опыт"){probe=r.probe;if(r.hz>0)hz=r.hz;live()}
        body.btn("Удалить сеанс"){
            AlertDialog.Builder(this).setMessage("Удалить сеанс с телефона?").setNegativeButton("Отмена",null).setPositiveButton("Удалить"){_,_->if(!file.delete())note("Не удалось удалить");history()}.show()
        }
    }
    override fun onActivityResult(code:Int,result:Int,data:Intent?){
        super.onActivityResult(code,result,data)
        if(code!=9 || result!=RESULT_OK)return
        val uri=data?.data?:return
        val file=selected?:return
        io.execute{
            val ok=runCatching{
                requireNotNull(contentResolver.openOutputStream(uri,"wt")).use{out->file.inputStream().use{it.copyTo(out)}}
            }.isSuccess
            runOnUiThread{note(if(ok)"CSV сохранён" else "Ошибка экспорта")}
        }
    }
    override fun onBackPressed(){
        waiting=false
        when{
            active!=null->stop()
            screen=="home"->super.onBackPressed()
            screen=="saving"->note("Идёт сохранение")
            else->home()
        }
    }
    companion object {private val io=Executors.newSingleThreadExecutor()}
}
