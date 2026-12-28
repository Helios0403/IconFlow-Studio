package studio.iconflow

import kotlin.math.*

enum class Tool(val en:String,val ru:String) {
    MOVE("Zoom / pan","Масштаб"), ERASE("Erase","Ластик"), RESTORE("Restore","Кисть"),
    WAND("Wand","Палочка"), COLOR("All of color","Весь цвет"), PICK("Eyedropper","Пипетка")
}

object Brush {
    fun line(a:ByteArray,n:Int,x0:Int,y0:Int,x1:Int,y1:Int,r:Int,restore:Boolean) {
        val steps=max(abs(x1-x0),abs(y1-y0)).coerceAtLeast(1)
        for(i in 0..steps) {
            val x=x0+(x1-x0)*i/steps
            val y=y0+(y1-y0)*i/steps
            for(v in max(0,y-r)..min(n-1,y+r)) for(u in max(0,x-r)..min(n-1,x+r)) {
                if((u-x)*(u-x)+(v-y)*(v-y)<=r*r) a[u+v*n]=if(restore) -1 else 0
            }
        }
    }

    fun select(a:ByteArray,n:Int,pixels:IntArray,seed:Int,tolerance:Float,connected:Boolean,restore:Boolean) {
        val c=pixels[seed]
        val limit=tolerance*tolerance*4*255*255
        fun similar(i:Int):Boolean {
            var d=0
            for(k in 0..24 step 8) {
                val v=((pixels[i] shr k) and 255)-((c shr k) and 255)
                d+=v*v
            }
            return d<=limit
        }
        val value:Byte=if(restore) -1 else 0
        if(!connected) {
            for(i in a.indices) if(similar(i)) a[i]=value
            return
        }
        val seen=BooleanArray(a.size)
        val q=IntArray(a.size)
        var head=0; var tail=0
        fun add(i:Int) {
            if(i in a.indices && !seen[i] && similar(i)) {seen[i]=true; q[tail++]=i}
        }
        add(seed)
        while(head<tail) {
            val i=q[head++]; a[i]=value
            if(i%n>0) add(i-1)
            if(i%n<n-1) add(i+1)
            add(i-n);add(i+n)
        }
    }
}
