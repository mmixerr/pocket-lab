package lab.pocket

import android.content.Context
import android.graphics.*
import android.view.View
import java.util.Locale
import kotlin.math.*

val mint=0xff67ebc1.toInt()
val inks=intArrayOf(mint,0xffffb576.toInt(),0xffa6adff.toInt())
val pale=0xffabbdd1.toInt()
val white=0xfff0f5ff.toInt()
val dark=0xff0c1320.toInt()
val panel=0xff182436.toInt()
fun number(x:Double):String = when {
    !x.isFinite()->"—"
    x==0.0->"0"
    abs(x)<.001->String.format(Locale.US,"%.2g",x)
    else->String.format(Locale.US,"%.3f",x).trimEnd('0').trimEnd('.')
}.replace('.',',')

class Plot(c:Context):View(c){
    var points:List<Point> = emptyList()
    var full=false
    var bars:FloatArray?=null
    private val d=resources.displayMetrics.density
    private val p=Paint(Paint.ANTI_ALIAS_FLAG).apply{textSize=d*11;strokeWidth=d*1.6f}
    override fun onDraw(canvas:Canvas){
        val w=width.toFloat()
        val h=height-24*d
        val b=bars
        p.color=pale
        if(b!=null){
            canvas.drawText("0",0f,height-6*d,p)
            canvas.drawText("22,05 кГц",w-60*d,height-6*d,p)
            p.color=inks[2]
            for(i in b.indices) canvas.drawRect(w*i/b.size,h*(1-b[i]),w*(i+.85f)/b.size,h,p)
            return
        }
        if(points.isEmpty()){
            canvas.drawText("Пока нет отсчётов",8*d,h/2,p)
            return
        }
        val end=points.last().us
        val begin=if(full) 0L else max(0L,end-10000000)
        val range=max(1L,end-begin)
        var lo=Float.POSITIVE_INFINITY
        var hi=-lo
        var start=points.lastIndex
        while(start>0 && points[start-1].us>=begin) start--
        for(i in start..points.lastIndex) for(x in points[i].v){lo=min(lo,x);hi=max(hi,x)}
        val left=max(p.measureText(number(lo.toDouble())),p.measureText(number(hi.toDouble())))+9*d
        val top=13*d
        for(i in 0..4){
            p.color=0xff324258.toInt()
            val y=top+(h-top)*i/4
            canvas.drawLine(left,y,w,y,p)
        }
        p.color=pale
        canvas.drawText(number(hi.toDouble()),0f,top+3*d,p)
        if(hi!=lo)canvas.drawText(number(lo.toDouble()),0f,h,p)
        canvas.drawText(if(full)"0 с" else "−"+number((end-begin)/1e6)+" с",left,height-5*d,p)
        val last=if(full) number(end/1e6)+" с" else "сейчас"
        canvas.drawText(last,w-p.measureText(last),height-5*d,p)
        val scale=if(lo==hi) 0f else (h-top)/(hi-lo)
        for(axis in points.last().v.indices){
            p.color=inks[axis]
            var x0=0f
            var y0=0f
            for(i in start..points.lastIndex){
                val pt=points[i]
                val x=left+(w-left-3*d)*(pt.us-begin).toFloat()/range
                val y=if(scale==0f) (top+h)/2 else top+(hi-pt.v[axis])*scale
                if(i>start && pt.us-points[i-1].us<1500000L) canvas.drawLine(x0,y0,x,y,p)
                else canvas.drawCircle(x,y,2*d,p)
                x0=x;y0=y
            }
            canvas.drawCircle(x0,y0,3*d,p)
        }
    }
}
