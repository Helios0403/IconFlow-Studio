package studio.iconflow

import android.graphics.Bitmap
import androidx.core.graphics.scale
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import kotlin.math.*

private data class Frame(val art:Artwork,val local:Style,val fixed:Boolean)
private class History(first:Frame) {
    var current by mutableStateOf(first)
    val undo=mutableStateListOf<Frame>()
    val redo=mutableStateListOf<Frame>()
    fun push(next:Frame) {
        if(next==current) return
        if(undo.size>=18) undo.removeAt(0)
        undo.add(current); current=next; redo.clear()
    }
    fun back() { if(undo.isNotEmpty()){redo.add(current);current=undo.removeAt(undo.lastIndex)} }
    fun forward() { if(redo.isNotEmpty()){undo.add(current);current=redo.removeAt(redo.lastIndex)} }
}

@Composable fun IconEditor(m:StudioModel,app:AppIcon,paper:Bitmap,back:()->Unit) {
    val context=LocalContext.current
    val link=m.links[app.id]
    val scope=rememberCoroutineScope()
    var history by remember(app) { mutableStateOf<History?>(null) }
    var mode by remember { mutableIntStateOf(0) }
    var tool by remember { mutableStateOf(Tool.MOVE) }
    var tab by remember { mutableIntStateOf(0) }
    var radius by remember {mutableFloatStateOf(.035f)}
    var tolerance by remember {mutableFloatStateOf(.08f)}
    var restore by remember {mutableStateOf(false)}
    var busy by remember { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember {mutableStateOf(Offset.Zero)}
    var native by remember { mutableStateOf(listOf<Method>()) }
    val handler=CoroutineExceptionHandler { _,e->m.error=e.localizedMessage ?: e.javaClass.simpleName;busy=false }
    LaunchedEffect(app) {
        try {
            val art=m.engine.art(app,link,512)
            history=History(Frame(art,link?.style ?: Style(),link?.painted==true))
            native=withContext(Dispatchers.IO) {
                val layers=m.engine.catalog.layers(app,128)
                buildList {
                    add(Method.AUTO)
                    if(layers.mono!=null) add(Method.MONO)
                    if(layers.front!=null) add(Method.FOREGROUND)
                    add(Method.VISION); add(Method.ALPHA)
                    if(m.engine.library(app,128)!=null) add(Method.LIBRARY)
                }
            }
        } catch(e:CancellationException){throw e}
        catch(e:Exception){m.error=e.message;back()}
    }
    val h=history
    if(h==null) { Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){CircularProgressIndicator()};return }
    val f=h.current
    val art=f.art
    val mask=art.mask
    val s=m.style.merge(f.local)
    val n=mask.n
    fun override(next:Style) {
        val changed=(s.values.keys+next.values.keys).filter { s[it]!=next[it] }
        val values=f.local.values+changed.associateWith { next[it] }
        h.push(f.copy(local=Style(values)))
    }
    fun alternate(method:Method,reset:Boolean=false) {
        scope.launch(handler) {
            busy=true
            val a=m.engine.art(app,null,512,method,true)
            h.push(Frame(a,if(reset) Style() else f.local,method!=Method.AUTO))
            busy=false;mode=0
        }
    }
    val save=rememberLauncherForActivityResult(CreateDocument("image/png")) { it?.let { uri->
        m.export(uri,Export.PNG,app,s,art)
    } }
    val load=rememberLauncherForActivityResult(OpenDocument()) { uri->
        if(uri!=null) scope.launch(handler) {
            busy=true
            val data=withContext(m.engine.workers) {
                val color=Images.decode(context,uri,512,true)
                val cut=Vision.segment(color.pixels(),512,true)
                Artwork(art.original,color,cut.copy(info=Quality(Method.LIBRARY,1f,"PNG / SVG")))
            }
            h.push(f.copy(art=data,fixed=true));mode=0;busy=false
        }
    }
    val rendered by produceState<RenderedIcon?>(null,s,art) {
        value=withContext(m.engine.workers){RenderedIcon(Renderer.render(art,s,512,app.isPlayStore),s)}
    }
    val result=rendered?.image
    val pixels=remember(art.color){art.color.pixels()}
    var scratch by remember { mutableStateOf<ByteArray?>(null) }
    val painted=if(mode==2) remember(mask,scratch) {
        val alpha=scratch ?: mask.alpha
        bitmap(IntArray(n*n) {
            val a=alpha[it].u()
            ((70+a*185/255) shl 24) or (pixels[it] and 0xffffff)
        },n)
    } else null
    val image=when(mode){1->art.original;2->painted;else->result}
    Column(Modifier.fillMaxSize()) {
        TitleBar(app.label,back) {
            Round(Glyph.UNDO,t("Undo","Отменить"),fg=if(h.undo.isEmpty()) palette.onSurfaceVariant else palette.primary,click=h::back)
            Round(Glyph.REDO,t("Redo","Повторить"),fg=if(h.redo.isEmpty()) palette.onSurfaceVariant else palette.primary,click=h::forward)
            Round(Glyph.EXPORT,"PNG"){save.launch("${app.pkg}.png")}
        }
        Wallpaper(paper,Modifier.fillMaxWidth().weight(.43f).clip(card)) {
            BoxWithConstraints(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) {
                val dim=minOf(maxHeight,maxWidth)
                val gesture=if(mode!=2 || tool==Tool.MOVE) Modifier.pointerInput(mode,tool) {
                    detectTransformGestures { _,delta,ratio,_->
                        zoom=(zoom*ratio).coerceIn(1f,6f)
                        val limit=(zoom-1f)*size.width*.5f
                        pan=Offset((pan.x+delta.x).coerceIn(-limit,limit),(pan.y+delta.y).coerceIn(-limit,limit))
                    }
                } else Modifier.pointerInput(tool,radius,tolerance,restore,art,s,pan,zoom) {
                    awaitEachGesture {
                        val down=awaitFirstDown()
                        down.consume()
                        fun index(v:Float,shift:Float)=(((v-size.width*.5f-shift)/zoom/size.width+.5f)*n).toInt().coerceIn(0,n-1)
                        var x=index(down.position.x,pan.x);var y=index(down.position.y,pan.y)
                        val seed=y*n+x
                        if(tool==Tool.PICK) {
                            override(s.set("ink",pixels[seed] and 0xffffff).set("originalColors",0).set("auto",0))
                            mode=0;return@awaitEachGesture
                        }
                        val a=mask.alpha.copyOf()
                        if(tool==Tool.ERASE || tool==Tool.RESTORE) {
                            fun dab(u:Int,v:Int) {
                                Brush.line(a,n,x,y,u,v,(radius*n).roundToInt(),tool==Tool.RESTORE)
                                x=u; y=v; scratch=a.copyOf()
                            }
                            dab(x,y)
                            do {
                                val event=awaitPointerEvent()
                                val pointer=event.changes.first()
                                if(pointer.pressed) {
                                    dab(index(pointer.position.x,pan.x),index(pointer.position.y,pan.y))
                                    pointer.consume()
                                }
                            } while(event.changes.any { it.pressed })
                        } else Brush.select(a,n,pixels,seed,tolerance,tool==Tool.WAND,restore)
                        val changed=mask.copy(alpha=a,info=Quality(Method.MANUAL,1f,"α"))
                        h.push(f.copy(art=art.copy(mask=changed),fixed=true))
                        scratch=null
                    }
                }
                Box(Modifier.size(dim).then(gesture)) {
                    if(image!=null) Image(image.asImageBitmap(),app.label,Modifier.fillMaxSize()
                        .graphicsLayer { scaleX=zoom;scaleY=zoom;translationX=pan.x;translationY=pan.y }
                        .then(if(mode==0 && zoom==1f) Modifier.liquid(rendered?.style ?: s) else Modifier))
                }
            }
            if(busy) CircularProgressIndicator(Modifier.align(Alignment.Center))
            if(zoom>1) Text("1×",Modifier.align(Alignment.BottomEnd).padding(10.dp).clip(capsule)
                .background(Color.Black.copy(.6f)).clickable {zoom=1f;pan=Offset.Zero}.padding(11.dp),color=Color.White)
        }
        Chips(listOf(t("Result","Итог"),t("Original","Оригинал"),t("Mask","Маска"),t("Style","Стиль")),
            if(tab>0) 3 else mode){if(it==3){tab=1;mode=0}else {tab=0;mode=it}}
        key(tab,mode) {
            Column(Modifier.weight(.57f).verticalScroll(rememberScrollState())) {
                if(tab==0) {
                    if(mode==2) {
                        Chips(Tool.entries.map { t(it.en,it.ru) },tool.ordinal){tool=Tool.entries[it]}
                        when(tool) {
                            Tool.ERASE,Tool.RESTORE->Adjust(t("Brush size","Радиус кисти"),radius,.005f.. .15f){radius=it}
                            Tool.WAND,Tool.COLOR->{
                                Adjust(t("Color tolerance","Допуск цвета"),tolerance){tolerance=it}
                                SwitchLine(t("Restore selection","Восстановить выделенное"),restore){restore=it}
                            }
                            Tool.MOVE->Caption(t("Pinch to zoom. Drag to move. Dimmed pixels are hidden.",
                                "Сведите или разведите пальцы для масштаба. Затемнённые участки скрыты."))
                            Tool.PICK->Caption(t("Tap a color to use it for the logo.","Нажмите на цвет для окраски логотипа."))
                        }
                    } else {
                        Caption(app.id+" · v"+app.version)
                        Section(t("Extraction","Выделение логотипа"))
                        Caption("${mask.info.method} · ${(mask.info.confidence*100).roundToInt()}% · ${mask.info.detail}")
                        Chips(native.map { it.name },native.indexOf(mask.info.method)){alternate(native[it])}
                        if(app.isPlayStore) PlayGap(s,::override)
                        else Adjust(t("Separators","Толщина разделителей"),s["gap"],0f.. .06f){override(s.set("gap",it))}
                    }
                    if(mode==0) {
                        val shortcuts=remember { context.getSystemService(ShortcutManager::class.java) }
                        if(shortcuts.isRequestPinShortcutSupported) TextButton(enabled=result!=null && rendered?.style==s,onClick={
                            scope.launch(handler) {
                                val launch=Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                                    .setComponent(ComponentName.unflattenFromString(app.id))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                val tile=requireNotNull(result).scale(192,192)
                                val shortcut=ShortcutInfo.Builder(context,"pin:"+app.id).setIntent(launch)
                                    .setShortLabel(app.label).setIcon(Icon.createWithBitmap(tile)).build()
                                check(shortcuts.requestPinShortcut(shortcut,null))
                            }
                        }) { Text(t("Add shortcut to home screen","Добавить ярлык на рабочий стол")) }
                    }
                    Row {
                        TextButton(onClick={load.launch(arrayOf("image/png","image/svg+xml"))}){Text(t("Import","Импорт")+" PNG / SVG")}
                        TextButton(onClick={alternate(Method.AUTO,true)}){Text(t("Reset","Сбросить"))}
                    }
                } else {
                    Tabs(tab-1){tab=it+1}
                    if(f.local.values.isNotEmpty()) {
                        Caption(t("Fixed values · tap to inherit","Закреплено · нажмите для наследования"))
                        val keys=f.local.values.keys.toList()
                        val labels=keys.map { k -> when(k) {
                            "shape" -> t("Shape","Форма значка")
                            "corner" -> t("Corner","Угол")
                            "radius" -> t("Radius","Радиус")
                            "vertical" -> t("Orientation","Ориентация")
                            "playGap" -> t("Play gap","Линии Play")
                            "gap" -> t("Separators","Разделители")
                            else -> k
                        }}
                        Chips(labels,-1){h.push(f.copy(local=Style(f.local.values-keys[it])))}
                    }
                    Controls(s,tab-1,app,::override)
                }
            }
        }
        Action(t("Save icon","Сохранить иконку"),Glyph.CHECK,!busy) {
            busy=true
            scope.launch(handler) {m.saveIcon(app,f.local,art.takeIf { f.fixed });back()}
        }
        Spacer(Modifier.height(6.dp))
    }
}
