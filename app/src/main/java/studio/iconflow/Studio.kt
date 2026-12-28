package studio.iconflow

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.net.toUri
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.activity.compose.LocalActivity
import androidx.core.view.WindowCompat
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources

enum class Page(val en:String,val ru:String,val icon:Glyph) {
    HOME("Studio","Студия",Glyph.HOME), ALL("Apps","Приложения",Glyph.GRID),
    LIBRARY("Presets","Пресеты",Glyph.LIBRARY), EXPORT("Export","Экспорт",Glyph.EXPORT),
    SETTINGS("Settings","Настройки",Glyph.TUNE), EDIT("Edit style","Редактор стиля",Glyph.TUNE),
    DESKTOP("Home screen","Рабочий стол",Glyph.EXPAND), ICON("Icon","Иконка",Glyph.SPARK);
    @Composable fun label()=t(en,ru)
}

private val night=darkColorScheme(
    background=Color(0xff0c1018),surface=Color(0xff0c1018),onSurface=Color(0xfff3f5ff),
    surfaceContainer=Color(0xff191f2a),surfaceContainerHigh=Color(0xff242c39),
    onSurfaceVariant=Color(0xffa4afc2),primary=Color(0xffa7e7e2),onPrimary=Color(0xff082728),
    primaryContainer=Color(0xff1a4044),onPrimaryContainer=Color(0xffc7fffa))
private val day=lightColorScheme(background=Color(0xfff4f6fb),surface=Color(0xfff4f6fb),
    primary=Color(0xff086966),onPrimary=Color.White,surfaceContainer=Color.White,
    surfaceContainerHigh=Color(0xffe6ebf2),onSurface=Color(0xff141e2e),
    primaryContainer=Color(0xffceefeb),onPrimaryContainer=Color(0xff0d4341))

@Composable fun Studio(model:StudioModel=viewModel()) {
    val context=LocalContext.current
    val prefs=model.preferences
    val ru=when(prefs[langKey]){"ru"->true;"en"->false;else->LocalConfiguration.current.locales[0].language=="ru"}
    val dark=when(prefs[themeKey]){"light"->false;"system"->isSystemInDarkTheme();else->true}
    val activity=LocalActivity.current
    SideEffect {
        activity?.window?.let { window->
            val bars=WindowCompat.getInsetsController(window,window.decorView)
            bars.isAppearanceLightStatusBars=!dark
            bars.isAppearanceLightNavigationBars=!dark
        }
    }
    val resources=LocalResources.current
    val alpine=remember(resources) { BitmapFactory.decodeResource(resources,R.drawable.alpine) }
    val paper by produceState(alpine,prefs[paperKey]) {
        val path=prefs[paperKey].orEmpty()
        value=if(path.isEmpty()) alpine else withContext(Dispatchers.IO) {
            runCatching { Images.decode(context,path.toUri(),1920) }.getOrElse { alpine }
        }
    }
    val pick=rememberLauncherForActivityResult(OpenDocument()) { uri->
        if(uri!=null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            model.pref(paperKey,uri.toString())
        }
    }
    val choose={ pick.launch(arrayOf("image/*")) }
    var page by rememberSaveable { mutableStateOf(Page.HOME) }
    var parent by rememberSaveable { mutableStateOf(Page.HOME) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val icon=model.apps.firstOrNull { it.id==selected }
    val open:(AppIcon)->Unit={ parent=page; selected=it.id; page=Page.ICON }
    val back:()->Unit={ page=if(page==Page.ICON) parent else Page.HOME }
    BackHandler(page!=Page.HOME,onBack=back)
    val snack=remember { SnackbarHostState() }
    LaunchedEffect(model.error,model.saved) {
        model.error?.let { snack.showSnackbar(it); model.error=null }
        if(model.saved) { snack.showSnackbar(if(ru) "Экспорт завершён" else "Export complete"); model.saved=false }
    }
    MaterialTheme(colorScheme=if(dark) night else day) {
        CompositionLocalProvider(LocalRussian provides ru) {
            Surface(Modifier.fillMaxSize(),color=palette.background,contentColor=palette.onSurface) {
                Box(Modifier.safeDrawingPadding(),contentAlignment=Alignment.TopCenter) {
                    Column(Modifier.widthIn(max=760.dp).fillMaxSize().padding(horizontal=16.dp)) {
                        Box(Modifier.weight(1f)) {
                            when(page) {
                                Page.HOME,Page.ALL -> Browser(model,paper,page,{page=it},choose,open)
                                Page.DESKTOP -> Column {
                                    TitleBar(page.label(),back) { Round(Glyph.PHOTO,t("Wallpaper","Обои"),click=choose) }
                                    Wallpaper(paper,Modifier.fillMaxSize().clip(card)) { Grid(model,model.apps,Modifier.fillMaxSize(),open=open) }
                                }
                                Page.EDIT -> GlobalEditor(model,paper,back)
                                Page.ICON -> if(icon!=null) IconEditor(model,icon,paper,back)
                                    else TitleBar(t("Loading…","Загрузка…"),back)
                                Page.LIBRARY -> Library(model,paper) { page=Page.HOME }
                                Page.EXPORT -> ExportPage(model)
                                Page.SETTINGS -> Settings(model,choose,back)
                            }
                        }
                        if(page.ordinal<=Page.EXPORT.ordinal) Navigation(page){page=it}
                    }
                    if(page!=Page.EXPORT) model.progress?.let { job->
                        Row(Modifier.align(Alignment.BottomCenter).padding(bottom=72.dp).clip(capsule)
                            .background(palette.surfaceContainerHigh).padding(start=15.dp),verticalAlignment=Alignment.CenterVertically) {
                            Text("${job.done} / ${job.total} · ${job.label}",Modifier.widthIn(max=210.dp),maxLines=1)
                            Round(Glyph.CLOSE,t("Cancel","Отмена"),click=model::cancelExport)
                        }
                    }
                    SnackbarHost(snack,Modifier.align(Alignment.BottomCenter))
                }
            }
        }
    }
}

@Composable fun Navigation(current:Page,move:(Page)->Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical=7.dp)) {
        Page.entries.take(4).forEach { p->
            val active=current==p
            val color by animateColorAsState(if(active) palette.primary else palette.onSurfaceVariant)
            Column(Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).clickable { move(p) }.padding(vertical=6.dp),
                horizontalAlignment=Alignment.CenterHorizontally) {
                Mark(p.icon,22.dp,color)
                Spacer(Modifier.height(5.dp))
                Text(p.label(),color=color,fontWeight=if(active) FontWeight.Bold else FontWeight.Medium,
                    fontSize=11.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable fun Browser(m:StudioModel,paper:Bitmap,page:Page,move:(Page)->Unit,choose:()->Unit,open:(AppIcon)->Unit) {
    var search by rememberSaveable(page) { mutableStateOf("") }
    var filter by rememberSaveable(page) { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    var original by remember { mutableStateOf(false) }
    val review=m.results.filterValues { it.confidence<REVIEW }
    val apps=m.apps.filter {
        (it.label.contains(search,true)||it.pkg.contains(search,true)) &&
            when(filter){1->it.id in review; 2->it.id in m.links; 3->m.results[it.id]?.method==Method.MONO; else->true}
    }
    val filters=listOf(t("All apps","Все приложения"),t("Review","На проверку"),t("Customized","Изменённые"),t("Native mono","Системный монохром"))
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(64.dp),verticalAlignment=Alignment.CenterVertically) {
            if(page==Page.HOME) {
                Image(painterResource(R.drawable.ic_studio),null,Modifier.size(37.dp))
                Spacer(Modifier.width(10.dp))
                Text("IconFlow",fontSize=25.sp,letterSpacing=(-.8).sp,fontWeight=FontWeight.Bold)
                Text(" Studio",fontSize=21.sp,color=palette.onSurfaceVariant,fontWeight=FontWeight.Light)
            } else Text(filters[0],fontSize=24.sp,fontWeight=FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            IconButton(onClick={move(Page.SETTINGS)}){Icon(Icons.Default.Settings,Page.SETTINGS.label())}
        }
        Row(Modifier.fillMaxWidth().height(48.dp).clip(capsule).background(palette.surfaceContainer).padding(start=15.dp),
            verticalAlignment=Alignment.CenterVertically) {
            Mark(Glyph.SEARCH,20.dp,palette.onSurfaceVariant)
            BasicTextField(search,{search=it},Modifier.weight(1f).padding(horizontal=10.dp),
                textStyle=TextStyle(color=palette.onSurface,fontSize=15.sp),singleLine=true,
                cursorBrush=SolidColor(palette.primary),decorationBox={inner->
                    Box { if(search.isEmpty()) Text(if(filter==0) t("Search apps","Поиск приложений") else filters[filter],
                        color=palette.onSurfaceVariant,fontSize=15.sp,maxLines=1); inner() }
                })
            if(search.isNotEmpty()) Round(Glyph.CLOSE,t("Clear","Очистить")){search=""}
            Box {
                Round(Glyph.FILTER,t("Filter","Фильтр"),fg=if(filter>0) palette.primary else palette.onSurface){menu=true}
                DropdownMenu(menu,{menu=false}) {
                    filters.forEachIndexed { index,name -> DropdownMenuItem(text={Text(name)},onClick={filter=index;menu=false},
                        trailingIcon={if(index==filter) Mark(Glyph.CHECK,17.dp)}) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().height(46.dp),verticalAlignment=Alignment.CenterVertically) {
            Mark(Glyph.CHECK,17.dp,palette.primary)
            Text(" ${m.results.size-review.size} / ${m.apps.size} "+t("ready","готово"),fontSize=13.sp)
            Spacer(Modifier.weight(1f))
            Text(t("Review","Проверить")+" · ${review.size}",Modifier.clip(capsule)
                .clickable {filter=if(filter==1) 0 else 1}.padding(7.dp),fontSize=13.sp,
                color=if(review.isNotEmpty()) Color(0xffe7a14d) else palette.onSurfaceVariant)
        }
        if(m.scanning) LinearProgressIndicator(progress={m.results.size.toFloat()/maxOf(1,m.apps.size)},modifier=Modifier.fillMaxWidth())
        Wallpaper(paper,Modifier.fillMaxWidth().weight(1f).clip(card).border(1.dp,Color.White.copy(.18f),card)) {
            Box(Modifier.matchParentSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Black.copy(.13f),Color.Transparent,Color.Black.copy(.23f)))))
            val home=page==Page.HOME
            if(apps.isNotEmpty()) Grid(m,apps,Modifier.fillMaxSize().padding(bottom=if(home) 61.dp else 0.dp),
                original=original,labels=!home,open=open)
            else Text(if(m.scanning) t("Reading icons…","Загрузка иконок…") else t("No matches","Ничего не найдено"),
                Modifier.align(Alignment.Center).background(Color.Black.copy(.55f),capsule).padding(14.dp),color=Color.White)
            if(home) Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                val bg=Color(0x7514253a)
                Row(Modifier.clip(capsule).background(if(original) Color.White else bg).clickable{original=!original}
                    .padding(horizontal=15.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
                    val fg=if(original) Color.Black else Color.White
                    Mark(Glyph.SPLIT,18.dp,fg)
                    Text("  "+if(original) t("After","После") else t("Before","До"),color=fg,fontSize=14.sp)
                }
                Spacer(Modifier.weight(1f))
                Round(Glyph.PHOTO,t("Wallpaper","Обои"),bg,Color.White,choose)
                Round(Glyph.EXPAND,t("Home screen","Рабочий стол"),bg,Color.White){move(Page.DESKTOP)}
            }
        }
        if(page==Page.HOME) Row(Modifier.fillMaxWidth().padding(top=13.dp).clip(RoundedCornerShape(21.dp))
            .background(palette.primary).clickable { move(Page.EDIT) }.padding(horizontal=18.dp,vertical=12.dp),
            verticalAlignment=Alignment.CenterVertically) {
            Mark(Glyph.TUNE,24.dp,palette.onPrimary)
            Column(Modifier.weight(1f).padding(horizontal=14.dp)) {
                Text(t("Style all apps","Стиль для всех"),fontWeight=FontWeight.SemiBold,fontSize=16.sp,color=palette.onPrimary)
                Text(m.style.finish.label(),fontSize=12.sp,color=palette.onPrimary.copy(.75f))
            }
            Mark(Glyph.NEXT,20.dp,palette.onPrimary)
        }
    }
}
