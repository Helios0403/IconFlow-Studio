package studio.iconflow

import kotlin.math.*

// Measure width in units of the visible glyph, independent of adaptive-icon padding.
// Keep this field separate from alpha so zero width always restores the source.
internal class PlaySeparators(val span:Int,val distances:ByteArray) {
    companion object {
        fun from(m:Mask):PlaySeparators {
            var left=m.n; var right=-1; var top=m.n; var bottom=-1
            var count=0
            for(i in m.alpha.indices) if(m.alpha[i].u()>100) {
                val x=i%m.n; val y=i/m.n
                left=min(left,x); right=max(right,x)
                top=min(top,y); bottom=max(bottom,y)
                count++
            }
            val w=right-left+1; val h=bottom-top+1
            val span=max(1,max(w,h))
            val original=PlaySeparators(span,m.seams)
            if(w<24 || h<24 || w.toFloat()/h !in .75f..1.3f ||
                count.toFloat()/(w*h) !in .32f.. .65f ||
                m.info.method==Method.LIBRARY || m.info.method==Method.MANUAL) return original

            // Reject non-triangular variants. A wide vertical base should be on the left.
            fun thickness(x:Int)=(top..bottom).count {m.alpha[it*m.n+x].u()>100}
            if(thickness(left+w/6)<h*.56f || thickness(left+w*5/6)>h*.36f) return original

            // The two cuts of a standard Play glyph are diagonals. Estimate their common
            // intersection from detected color changes. Monochrome-only variants may
            // have no color boundaries, so fall back to the proportions of the mark.
            val cy=(top+bottom)*.5f
            val votes=IntArray(w)
            for(i in m.seams.indices) if(m.seams[i].u()==0 && m.alpha[i].u()>100) {
                val dx=i%m.n-left
                val dy=abs(i/m.n-cy).roundToInt()
                if(dx+dy in votes.indices) votes[dx+dy]++
                if(dx-dy in votes.indices) votes[dx-dy]++
            }
            val center=(w*32/100..w*55/100).maxBy { votes[it] }
            val cx=left+if(votes[center]>=max(3,w/30)) center.toFloat() else .407f*(w-1)
            val distances=ByteArray(m.alpha.size){ i->
                val d=abs(abs(i%m.n-cx)-abs(i/m.n-cy))*.7071068f
                (8*d).roundToInt().coerceAtMost(255).toByte()
            }
            return PlaySeparators(span,distances)
        }
    }
}
