package studio.iconflow

import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

val LocalRussian=staticCompositionLocalOf { false }
@Composable fun t(en:String,ru:String)=if(LocalRussian.current) ru else en
@Composable fun Finish.label()=t(title,ru)
val palette @Composable get()=MaterialTheme.colorScheme
val capsule=RoundedCornerShape(50)
val card=RoundedCornerShape(24.dp)

// Keep the end caps proportional to the 200 x 52 reference. Only the straight
// segment grows with the label, so wide buttons don't stretch the corners.
internal val actionShape = GenericShape { size, _ ->
    val w = size.width
    val h = size.height
    val r = size.minDimension / 2
    val k = r * (17.5f / 26f)
    moveTo(r, 0f)
    lineTo(w - r, 0f)
    cubicTo(w - r + k, 0f, w, r - k, w, r)
    lineTo(w, h - r)
    cubicTo(w, h - r + k, w - r + k, h, w - r, h)
    lineTo(r, h)
    cubicTo(r - k, h, 0f, h - r + k, 0f, h - r)
    lineTo(0f, r)
    cubicTo(0f, r - k, r - k, 0f, r, 0f)
    close()
}

enum class Glyph(val data:String) {
    HOME("M3 10 L12 3 21 10 V19 Q21 21 19 21 H15 V14 H9 V21 H5 Q3 21 3 19 Z"),
    GRID("M3 3 H10 V10 H3 Z M14 3 H21 V10 H14 Z M3 14 H10 V21 H3 Z M14 14 H21 V21 H14 Z"),
    LIBRARY("M12 2 L22 7 12 12 2 7 Z M2 12 L12 17 22 12 M2 17 L12 22 22 17"),
    EXPORT("M12 16 V2 M6 8 L12 2 18 8 M4 13 V19 Q4 21 6 21 H18 Q20 21 20 19 V13"),
    TUNE("M3 6 H8 M13 6 H21 M3 17 H13 M18 17 H21 M8 6 A2.5 2.5 0 1 1 13 6 A2.5 2.5 0 1 1 8 6 M13 17 A2.5 2.5 0 1 1 18 17 A2.5 2.5 0 1 1 13 17"),
    SEARCH("M3 10.5 A7.5 7.5 0 1 1 18 10.5 A7.5 7.5 0 1 1 3 10.5 M16 16 L21 21"),
    PHOTO("M6 3 H18 Q21 3 21 6 V18 Q21 21 18 21 H6 Q3 21 3 18 V6 Q3 3 6 3 Z M3 17 L9 11 14 16 17 13 21 17 M14 8 A1.5 1.5 0 1 1 17 8 A1.5 1.5 0 1 1 14 8"),
    EXPAND("M3 9 V3 H9 M15 3 H21 V9 M21 15 V21 H15 M9 21 H3 V15"),
    SPLIT("M12 2 V22 M8 4 H5 Q3 4 3 6 V18 Q3 20 5 20 H8 M16 4 H19 Q21 4 21 6 V18 Q21 20 19 20 H16 M16 9 L20 5 M16 14 L21 9 M16 19 L21 14"),
    BACK("M20 12 H4 M11 5 L4 12 11 19"),
    NEXT("M9 5 L16 12 9 19"),
    CHECK("M4 13 L9 18 20 6"),
    CLOSE("M5 5 L19 19 M5 19 L19 5"),
    PLUS("M4 12 H20 M12 4 V20"),
    UNDO("M9 4 L3 10 9 16 M4 10 H14 Q21 10 21 17 V20"),
    REDO("M15 4 L21 10 15 16 M20 10 H10 Q3 10 3 17 V20"),
    FILTER("M3 6 H21 M6 12 H18 M10 18 H14"),
    SPARK("M10 4 Q10 12 2 13 Q10 14 10 22 Q11 14 18 13 Q11 12 10 4 Z M18 2 V8 M15 5 H21")
}

@Composable fun Mark(g:Glyph,size:Dp=22.dp,tint:Color=LocalContentColor.current) {
    val p=remember(g){ PathParser().parsePathString(g.data).toPath() }
    Canvas(Modifier.size(size)) {
        scale(this.size.width/24f, pivot=Offset.Zero) {
            drawPath(p,tint,style=Stroke(1.8f,cap=StrokeCap.Round,join=StrokeJoin.Round))
        }
    }
}

@Composable fun Round(g:Glyph,label:String,bg:Color=palette.surfaceContainer,fg:Color=palette.onSurface,click:()->Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).background(bg).semantics {contentDescription=label}
        .clickable(onClick=click),contentAlignment=Alignment.Center){ Mark(g,21.dp,fg) }
}

@Composable fun TitleBar(title:String,back:()->Unit,end:@Composable RowScope.()->Unit={}) {
    Row(Modifier.fillMaxWidth().padding(vertical=9.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Round(Glyph.BACK,t("Back","Назад"),click=back)
        Text(title,Modifier.weight(1f),fontSize=22.sp,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
        end()
    }
}

@Composable fun Chips(labels:List<String>,selected:Int,select:(Int)->Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical=5.dp),horizontalArrangement=Arrangement.spacedBy(7.dp)) {
        labels.forEachIndexed { index,label ->
            val active=index==selected
            Text(label,Modifier.clip(capsule).background(if(active) palette.primary else palette.surfaceContainerHigh)
                .clickable { select(index) }.padding(horizontal=15.dp,vertical=10.dp),
                fontSize=13.sp,fontWeight=FontWeight.Medium,color=if(active) palette.onPrimary else palette.onSurface)
        }
    }
}

@Composable fun Caption(text:String) {
    Text(text,fontSize=13.sp,lineHeight=19.sp,color=palette.onSurfaceVariant)
}
@Composable fun Section(title:String) {
    Text(title,Modifier.padding(top=16.dp,bottom=8.dp),fontSize=18.sp,fontWeight=FontWeight.SemiBold)
}

@Composable fun Action(label:String,icon:Glyph=Glyph.NEXT,enabled:Boolean=true,click:()->Unit) {
    Button(onClick=click,enabled=enabled,modifier=Modifier.fillMaxWidth().heightIn(min=52.dp),shape=actionShape) {
        Text(label,Modifier.weight(1f),fontSize=16.sp,fontWeight=FontWeight.SemiBold)
        Mark(icon)
    }
}

internal data class RenderedIcon(val image:Bitmap, val style:Style)

@Composable fun Tile(model:StudioModel,app:AppIcon,s:Style,modifier:Modifier=Modifier) {
    val link=model.links[app.id]
    val img by produceState<RenderedIcon?>(null,app,link,s,model.libraryRevision) {
        try { value=RenderedIcon(model.engine.preview(app,link,s),s) }
        catch(e:CancellationException){throw e}
        catch(_:Exception){value=null}
    }
    val shape=RoundedCornerShape(28)
    val image=img
    if(image!=null) Image(image.image.asImageBitmap(),app.label,modifier.aspectRatio(1f).liquid(image.style))
    else Box(modifier.aspectRatio(1f).padding(5.dp).clip(shape).background(Color.White.copy(.13f)),
        contentAlignment=Alignment.Center) { Text(app.label.take(1),color=Color.White) }
}

@Composable fun Grid(model:StudioModel,apps:List<AppIcon>,modifier:Modifier,style:Style=model.style,
                     original:Boolean=false,labels:Boolean=true,open:(AppIcon)->Unit) {
    LazyVerticalGrid(GridCells.Adaptive(if(labels) 72.dp else 62.dp),modifier,
        contentPadding=PaddingValues(horizontal=12.dp,vertical=16.dp),verticalArrangement=Arrangement.spacedBy(13.dp),
        horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        items(apps,key={it.id}) { app ->
            val s=if(original) Style.preset(Finish.ORIGINAL) else style.merge(model.links[app.id]?.style ?: Style())
            Column(Modifier.clip(RoundedCornerShape(16.dp)).clickable { open(app) },horizontalAlignment=Alignment.CenterHorizontally) {
                Box {
                    Tile(model,app,s,Modifier.fillMaxWidth(.91f).widthIn(max=96.dp))
                    if((model.results[app.id]?.confidence ?: 1f)<REVIEW)
                        Box(Modifier.align(Alignment.TopEnd).padding(4.dp).size(9.dp).background(Color(0xffffb858),CircleShape)
                            .border(1.dp,Color(0x63221305),CircleShape))
                }
                if(labels) Text(app.label,style=TextStyle(fontSize=12.sp,color=Color.White,shadow=Shadow(Color.Black,Offset(0f,2f),7f)),
                    maxLines=1,overflow=TextOverflow.Ellipsis,textAlign=TextAlign.Center)
            }
        }
    }
}
