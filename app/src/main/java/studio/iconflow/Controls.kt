package studio.iconflow

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlin.math.*

@Composable fun preset(f:Finish):Style {
    if(f==Finish.MATERIAL && Build.VERSION.SDK_INT>=31){
        val colors=dynamicLightColorScheme(LocalContext.current)
        return Style.preset(f,colors.primaryContainer.toArgb(),colors.onPrimaryContainer.toArgb())
    }
    return Style.preset(f)
}

@Composable fun GlobalEditor(model:StudioModel,paper:Bitmap,back:()->Unit) {
    var draft by remember(model.style) { mutableStateOf(model.style) }
    var tab by remember { mutableIntStateOf(0) }
    var focus by remember { mutableStateOf<AppIcon?>(null) }
    Column(Modifier.fillMaxSize()) {
        TitleBar(t("Edit style","Редактор стиля"),back) {
            Round(Glyph.UNDO,t("Reset","Сбросить")){draft=Style()}
        }
        Wallpaper(paper,Modifier.fillMaxWidth().weight(.34f).clip(card)) {
            val icon=focus
            if(icon==null) Grid(model,model.apps,Modifier.fillMaxSize(),draft,labels=false,open={focus=it})
            else {
                val style=draft.merge(model.links[icon.id]?.style ?: Style())
                Tile(model,icon,style,Modifier.align(Alignment.Center).fillMaxHeight().clickable { focus=null })
                Box(Modifier.align(Alignment.TopEnd).padding(10.dp)) {
                    Round(Glyph.GRID,t("Grid","Сетка")){focus=null}
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Tabs(tab){tab=it}
        key(tab) {
            Column(Modifier.weight(.66f).verticalScroll(rememberScrollState())) {
                Controls(draft,tab){draft=it}
                Spacer(Modifier.height(16.dp))
            }
        }
        Action(t("Apply to all","Применить ко всем"),Glyph.CHECK) { model.applyStyle(draft);back() }
        Spacer(Modifier.height(6.dp))
    }
}
@Composable fun Tabs(tab:Int,onTab:(Int)->Unit) {
    val tabs=listOf(0 to t("Style","Стиль"),4 to t("Shape","Форма"),1 to t("Plate","Фон"),
        2 to t("Logo","Логотип"),3 to t("Glass","Стекло"))
    Row(Modifier.fillMaxWidth().padding(vertical=6.dp).clip(capsule).background(palette.surfaceContainer).padding(3.dp)) {
        for((index,label) in tabs) {
            val active=index==tab
            Box(Modifier.weight(if(index==2) 1.21f else 1f).clip(capsule)
                .background(if(active) palette.primary else Color.Transparent)
                .semantics {selected=active;role=Role.Tab}.clickable { onTab(index) }
                .heightIn(min=40.dp),contentAlignment=Alignment.Center) {
                Text(label, fontSize=13.sp, fontWeight=FontWeight.Medium, maxLines=1,
                    overflow=TextOverflow.Ellipsis,color=if(active) palette.onPrimary else palette.onSurface)
            }
        }
    }
}

@Composable fun Adjust(label:String,v:Float,range:ClosedFloatingPointRange<Float> = 0f..1f,
                       reset:(()->Unit)?=null,set:(Float)->Unit) {
    Column(Modifier.padding(top=6.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(label,Modifier.weight(1f),fontSize=14.sp)
            val value=if(range.endInclusive>2f) v.roundToInt().toString()
                else if (range.endInclusive<=.1f) "%.1f%%".format(v*100) else "${(v*100).roundToInt()}%"
            Text(value,color=palette.primary,fontSize=13.sp)
            if(reset!=null) Text(" ↺ ",Modifier.clickable(onClick=reset),color=palette.primary,fontSize=18.sp)
        }
        Slider(v.coerceIn(range),set,valueRange=range,modifier=Modifier.height(40.dp))
    }
}

@Composable fun SwitchLine(label:String,value:Boolean,change:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().clickable {change(!value)}.padding(vertical=2.dp),verticalAlignment=Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f),fontSize=15.sp)
        Switch(value,change)
    }
}

@Composable fun PlayGap(s:Style,change:(Style)->Unit) {
    Adjust(t("Google Play separators","Разделители Google Play"),s.playGap,0f.. .1f,
        reset={change(s.set("playGap",.056f))}) {change(s.set("playGap",it))}
}

@Composable fun ShapePicker(s:Style,change:(Style)->Unit) {
    val selectedShape=s.shape
    val enabled=s.on("plate") && (s.finish!=Finish.ORIGINAL || s.on("reshape"))
    val label=if(enabled) t(selectedShape.en,selectedShape.ru) else t("Off","Отключено")
    Row(Modifier.fillMaxWidth().padding(top=6.dp,bottom=12.dp),verticalAlignment=Alignment.CenterVertically) {
        Text(t("Icon shape","Форма иконок"),Modifier.weight(1f),fontSize=17.sp,fontWeight=FontWeight.SemiBold)
        Text(label,color=palette.primary,fontSize=14.sp)
    }
    if(enabled) when(selectedShape) {
        IconShape.ROUNDED -> Adjust(t("Corner radius","Радиус углов"),s["radius"],0f.. .5f) {change(s.set("radius",it))}
        IconShape.DROP -> {
            Caption(t("Pointed corner","Острый угол"))
            Row(Modifier.fillMaxWidth().padding(vertical=5.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                listOf("↘","↙","↖","↗").forEachIndexed { index,arrow ->
                    val active=s.geometry.direction==index
                    val name=listOf(t("Bottom right","Справа внизу"),t("Bottom left","Слева внизу"),
                        t("Top left","Слева вверху"),t("Top right","Справа вверху"))[index]
                    Box(Modifier.weight(1f).clip(capsule).background(if(active) palette.primary else palette.surfaceContainerHigh)
                        .semantics {selected=active;role=Role.RadioButton;contentDescription=name}
                        .clickable { change(s.set("corner",index)) }.height(44.dp),contentAlignment=Alignment.Center) {
                        Text(arrow,fontSize=20.sp,color=if(active) palette.onPrimary else palette.onSurface)
                    }
                }
            }
        }
        IconShape.PILL -> Chips(listOf(t("Horizontal","Горизонтально"),t("Vertical","Вертикально")),
            s.geometry.direction){change(s.set("vertical",it))}
        else -> Unit
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width=maxWidth.value/LocalDensity.current.fontScale
        val columns=when {width>=560 -> 6; width>=332 -> 4; width>=235 -> 3; else -> 2}
        Column(verticalArrangement=Arrangement.spacedBy(7.dp)) {
            for(row in IconShape.entries.chunked(columns)) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                    for(shape in row) {
                        val active=enabled && selectedShape==shape
                        val preview=s.set("shape",shape.id).geometry
                        val mask=remember(preview){preview.silhouette(96).asImageBitmap()}
                        val name=t(shape.en,shape.ru)
                        val border=if(active) palette.primary else palette.onSurface.copy(alpha=.055f)
                        val container=RoundedCornerShape(17.dp)
                        Column(Modifier.weight(1f).clip(container)
                            .background(if(active) palette.primaryContainer else palette.surfaceContainer)
                            .border(if(active) 1.5.dp else 1.dp,border,container)
                            .semantics {selected=active; role=Role.RadioButton}
                            .clickable {
                                val next=s.set("plate",1).set("shape",shape.id)
                                change(if(s.finish==Finish.ORIGINAL) next.set("reshape",1) else next)
                            }.padding(horizontal=1.dp,vertical=9.dp),
                            horizontalAlignment=Alignment.CenterHorizontally) {
                            Image(mask,null,Modifier.size(34.dp),
                                colorFilter=ColorFilter.tint(if(active) palette.primary else palette.onSurface.copy(.84f)))
                            Spacer(Modifier.height(6.dp))
                            Text(name,fontSize=if(name.length>11) 9.sp else 11.sp,fontWeight=FontWeight.Medium,maxLines=1,
                                overflow=TextOverflow.Ellipsis,color=if(active) palette.primary else palette.onSurface)
                        }
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(8.dp))
    if(s.finish==Finish.ORIGINAL) SwitchLine(t("Shape the original","Изменить форму оригинала"),enabled) {
        change(s.set("reshape",if(it) 1 else 0).set("plate",1))
    }
    Caption(t("PNG, APK and MTZ exports include the shape. Re-export the pack after a change.",
        "Форма сохраняется в PNG, APK и MTZ. После изменения экспортируйте набор заново."))
}

@Composable fun Controls(s:Style,tab:Int,app:AppIcon?=null,change:(Style)->Unit) {
    @Composable fun number(key:String,en:String,ru:String,min:Float=0f,max:Float=1f) {
        Adjust(t(en,ru),s[key],min..max){change(s.set(key,it))}
    }
    @Composable fun flag(key:String,en:String,ru:String) {
        SwitchLine(t(en,ru),s.on(key)){change(s.set(key,if(it) 1 else 0))}
    }
    @Composable fun color(key:String,en:String,ru:String) {
        ColorLine(t(en,ru),s.rgb(key)){change(s.set(key,it and 0xffffff))}
    }
    when(tab) {
        0 -> {
            val styles=Finish.entries.map { preset(it) }
            Finish.entries.forEach { f ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp))
                    .background(if(f==s.finish) palette.primaryContainer else Color.Transparent)
                    .clickable {
                        val geometry=s.values.filterKeys { it in setOf("shape","corner","vertical","radius") }
                        change(styles[f.ordinal].merge(Style(geometry)))
                    }.padding(14.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    Mark(if(f.glass) Glyph.SPARK else Glyph.LIBRARY,20.dp,palette.primary)
                    Text(f.label(),Modifier.weight(1f).padding(start=12.dp),fontWeight=FontWeight.Medium)
                    if(f==s.finish) Mark(Glyph.CHECK,20.dp,palette.primary)
                }
            }
        }
        4 -> ShapePicker(s,change)
        1 -> {
            flag("plate","Background","Показывать фон")
            if(s.on("plate")) {
                color("base","Tint","Цвет фона")
                number("opacity","Opacity","Непрозрачность")
                flag("gradient","Gradient","Градиент")
                if(s.on("gradient")) color("end","Second color","Второй цвет")
                number("texture","Grain texture","Зернистость")
                number("lightness","Brightness","Яркость",0f,2f)
                number("contrast","Contrast","Контраст",0f,2f)
                number("saturation","Saturation","Насыщенность",0f,2f)
            }
        }
        2 -> {
            color("ink","Logo color","Цвет логотипа")
            flag("originalColors","Original colors","Исходные цвета")
            flag("auto","Auto contrast","Автоконтраст")
            flag("invert","Invert","Инверсия")
            number("alpha","Opacity","Непрозрачность")
            number("scale","Scale","Масштаб",.15f,1.3f)
            if(app==null || app.isPlayStore) PlayGap(s,change)
            if(app==null) {
                Adjust(t("Other separators","Остальные разделители"),s["gap"],0f.. .06f) {
                    change(s.set("playGap",s.playGap).set("gap",it))
                }
            } else if(!app.isPlayStore) number("gap","Separators","Толщина разделителей",0f,.06f)
            number("x","Horizontal","Смещение по X",-.5f,.5f)
            number("y","Vertical","Смещение по Y",-.5f,.5f)
            number("rotate","Rotation °","Поворот °",-180f,180f)
            number("weight","Line weight","Толщина линий",-.03f,.03f)
            flag("outline","Outline only","Только контур")
            number("stroke","Stroke","Обводка",0f,.04f)
            number("glow","Glow","Свечение")
            number("logoShadow","Logo shadow","Тень логотипа")
        }
        3 -> {
            if(!s.finish.glass) Caption(t("Choose a glass style to see these effects.","Выберите стеклянный стиль, чтобы увидеть эффекты."))
            Caption(t("Blur, refraction and dispersion sample the preview wallpaper. PNG keeps a transparent rim and lighting.",
                "Размытие, преломление и дисперсия работают с обоями в предпросмотре. В PNG остаются прозрачность, кромка и свет."))
            number("blur","Blur","Размытие")
            number("bend","Refraction","Преломление")
            number("distort","Distortion","Искажение")
            number("depth","Glass thickness","Толщина стекла")
            number("rim","Rim width","Ширина кромки",0f,.055f)
            number("shine","Highlights","Блики")
            number("angle","Light direction °","Направление света °",0f,360f)
            number("reflect","Reflection","Отражение")
            number("inside","Inner shadow","Внутренняя тень")
            number("outside","Outer shadow","Внешняя тень")
            number("frost","Frost","Матирование")
            number("aberration","Chromatic aberration","Хроматическая аберрация")
            number("noise","Noise","Шум")
        }
    }
}

@Composable fun ColorLine(title:String,rgb:Int,change:(Int)->Unit) {
    var showing by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clickable {showing=true}.padding(vertical=9.dp),verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.size(32.dp).clip(CircleShape).background(Color(rgb)).border(1.dp,Color.Gray,CircleShape))
        Text(title,Modifier.weight(1f).padding(start=11.dp),fontSize=15.sp)
        Caption("#%06X".format(rgb and 0xffffff))
    }
    if(showing) {
        var mode by remember { mutableIntStateOf(0) }
        var hex by remember { mutableStateOf("%06X".format(rgb and 0xffffff)) }
        var hsv by remember {mutableStateOf(FloatArray(3).also { android.graphics.Color.colorToHSV(rgb,it) })}
        fun select(x:Int) {
            change(x)
            hex="%06X".format(x and 0xffffff)
            hsv=FloatArray(3).also {android.graphics.Color.colorToHSV(x,it)}
        }
        AlertDialog(onDismissRequest={ showing=false },title={Text(title)},confirmButton={
            TextButton(onClick={showing=false}){Text(t("Done","Готово"))}
        },text={
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                    listOf(0xffffff,0x151825,0x57cde4,0x8bf6c1,0x8d79ff,0xfd8bbb,0xffb566).forEach {
                        Box(Modifier.size(29.dp).clip(CircleShape).background(Color(it or (255 shl 24))).clickable {select(it)})
                    }
                }
                Spacer(Modifier.height(12.dp))
                Box(Modifier.fillMaxWidth().height(38.dp).background(Color(rgb),capsule))
                Chips(listOf("HEX","RGB","HSV"),mode){mode=it}
                when(mode){
                    0-> OutlinedTextField(hex,{ raw->
                        val next=raw.removePrefix("#").uppercase().filter {it in "0123456789ABCDEF"}.take(6)
                        hex=next
                        if(next.length==6) select(next.toInt(16))
                    },singleLine=true,prefix={Text("#")})
                    1->listOf("R","G","B").forEachIndexed { i,name->
                        val k=16-i*8
                        Adjust(name,((rgb shr k) and 255).toFloat(),0f..255f) {
                            select((rgb and (255 shl k).inv()) or (it.roundToInt() shl k))
                        }
                    }
                    else->listOf("H","S","V").forEachIndexed { i,name->
                        Adjust(name,hsv[i],0f..(if(i==0) 360f else 1f)) {
                            hsv=hsv.copyOf().apply { set(i,it) }
                            val x=android.graphics.Color.HSVToColor(hsv)
                            change(x); hex="%06X".format(x and 0xffffff)
                        }
                    }
                }
            }
        })
    }
}
