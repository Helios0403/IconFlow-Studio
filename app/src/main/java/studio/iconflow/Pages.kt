package studio.iconflow

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

@Composable fun Library(m:StudioModel,paper:Bitmap,home:()->Unit) {
    var dialog by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    Column {
        Section(t("My presets","Мои пресеты"))
        Action(t("Save current style","Сохранить текущий стиль"),Glyph.PLUS){name="";dialog=true}
        val built=Finish.entries.map { it.label() to preset(it) }
        LazyColumn(verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(vertical=14.dp)) {
            items(m.presets,key={it.name}) { p ->
                PresetItem(m,p.name,Style.parse(p.json),paper,home){m.removePreset(p)}
            }
            item { Section(t("Collection","Коллекция")) }
            items(built) { (title,s)-> PresetItem(m,title,s,paper,home) }
        }
    }
    if(dialog) AlertDialog(onDismissRequest={dialog=false},title={Text(t("New preset","Новый пресет"))},
        text={OutlinedTextField(name,{name=it.take(56)},singleLine=true,label={Text(t("Name","Название"))})},
        confirmButton={TextButton(enabled=name.isNotBlank(),onClick={m.savePreset(name);dialog=false}){
            Text(if(m.presets.any {it.name==name.trim()}) t("Replace","Заменить") else t("Save","Сохранить"))}})
}

@Composable fun PresetItem(m:StudioModel,name:String,s:Style,paper:Bitmap,home:()->Unit,remove:(()->Unit)?=null) {
    Wallpaper(paper,Modifier.fillMaxWidth().clip(card).clickable{m.applyStyle(s);home()}) {
        Column(Modifier.fillMaxWidth().background(Color(0x55080c19)).padding(15.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(name,Modifier.weight(1f),fontSize=18.sp,fontWeight=FontWeight.Bold,color=Color.White)
                if(remove!=null) IconButton(onClick=remove) { Icon(Icons.Default.Delete,t("Delete","Удалить"),tint=Color.White) }
                else Mark(Glyph.NEXT,19.dp,Color.White)
            }
            Spacer(Modifier.height(9.dp))
            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                m.apps.take(5).forEach { Tile(m,it,s,Modifier.weight(1f)) }
            }
        }
    }
}

@Composable fun Settings(m:StudioModel,choose:()->Unit,back:()->Unit) {
    val library=rememberLauncherForActivityResult(OpenMultipleDocuments()){ uris->if(uris.isNotEmpty())m.importMasks(uris) }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        TitleBar(Page.SETTINGS.label(),back)
        Section(t("Appearance","Оформление"))
        val themes=listOf("dark","light","system")
        Chips(listOf(t("Dark","Тёмное"),t("Light","Светлое"),t("System","Системное")),
            themes.indexOf(m.preferences[themeKey] ?: "dark")){m.pref(themeKey,themes[it])}
        Section(t("Language","Язык"))
        val languages=listOf("auto","ru","en")
        Chips(listOf(t("System","Системный"),"Русский","English"),languages.indexOf(m.preferences[langKey] ?: "auto")){
            m.pref(langKey,languages[it])
        }
        Section(t("Preview","Предпросмотр"))
        Action(t("Choose wallpaper","Выбрать обои"),Glyph.PHOTO,click=choose)
        TextButton(onClick={m.pref(paperKey,"")}){Text(t("Restore Alpine","Вернуть горный пейзаж"))}
        Section(t("App catalog","Каталог приложений"))
        Caption(t("Only launchable apps in this profile. Icon processing runs locally.",
            "Только запускаемые приложения текущего профиля. Обработка иконок выполняется на устройстве."))
        Spacer(Modifier.height(12.dp))
        Action(if(m.scanning) t("Stop analysis","Остановить анализ") else t("Refresh apps","Обновить список"),Glyph.GRID){
            if(m.scanning) m.cancelScan() else m.refresh()
        }
        Section(t("Local mask library","Библиотека масок"))
        Caption(t("Choose transparent PNG or SVG files named package.png or package_full.activity.svg. Names must match installed apps. Auto uses the library when confidence is low.",
            "Выберите прозрачные PNG или SVG с именем пакета или компонента, например com.example.png или com.example_com.example.Main.svg. При низкой уверенности автоматика проверит эту библиотеку."))
        TextButton(onClick={library.launch(arrayOf("image/png","image/svg+xml"))}){Text(t("Import masks","Импортировать маски"))}
        m.imported?.let { Caption(t("Imported","Импортировано")+" · $it") }
        Section("IconFlow Studio 1.4")
        Caption("OpenCV · Apache 2.0\nAndroidSVG · Apache 2.0\nAndroidX · Android apksig · Apache 2.0")
    }
}

@Composable fun ExportPage(m:StudioModel) {
    var type by rememberSaveable {mutableStateOf(Export.ZIP)}
    val zip=rememberLauncherForActivityResult(CreateDocument(Export.ZIP.mime)){ it?.let{u->m.export(u,Export.ZIP)} }
    val mtz=rememberLauncherForActivityResult(CreateDocument(Export.MTZ.mime)){ it?.let{u->m.export(u,Export.MTZ)} }
    val apk=rememberLauncherForActivityResult(CreateDocument(Export.APK.mime)){ it?.let{u->m.export(u,Export.APK)} }
    val json=rememberLauncherForActivityResult(CreateDocument(Export.JSON.mime)){ it?.let{u->m.export(u,Export.JSON)} }
    val dir=rememberLauncherForActivityResult(OpenDocumentTree()){ it?.let{u->m.export(u,Export.BATCH)} }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Section(t("Export & apply","Экспорт и применение"))
        val count=if(type==Export.MTZ) remember(m.apps){m.apps.distinctBy { it.pkg }.size} else m.apps.size
        Caption(t("Icons","Иконки")+" · $count · "+m.style.finish.label())
        Section(t("Format","Формат"))
        listOf(Export.ZIP,Export.APK,Export.MTZ,Export.BATCH,Export.JSON).forEach { e->
            val desc=when(e){
                Export.ZIP -> t("ZIP with PNG and XML","ZIP с PNG и XML")
                Export.APK -> t("Installable icon pack","Устанавливаемый набор APK")
                Export.MTZ -> t("Xiaomi theme (MTZ)","Тема Xiaomi (MTZ)")
                Export.BATCH->t("PNG files in a folder","Файлы PNG в папку")
                else ->t("Style preset (JSON)","Пресет стиля (JSON)")
            }
            Row(Modifier.fillMaxWidth().clickable {type=e},verticalAlignment=Alignment.CenterVertically){
                RadioButton(e==type,{type=e}); Text(desc)
            }
        }
        if(type==Export.MTZ) {
            Caption(t("216 × 216 PNG · One static icon per package. Choose your shape before export. Local import must be available in Xiaomi Themes.",
                "PNG 216 × 216 · Один статичный значок на пакет. Выберите форму до экспорта. Для установки нужен локальный импорт в «Темах» Xiaomi."))
        } else if(type!=Export.JSON) {
            Chips(listOf("512 × 512","1024 × 1024"),if(m.preferences[resolutionKey]==1024) 1 else 0) {
                m.pref(resolutionKey,if(it==1)1024 else 512)
            }
            Caption(t("Static transparency. Detail depends on the source. Open an icon to export just that PNG.",
                "Статичная прозрачность. Детализация зависит от исходника. Для одного PNG откройте нужную иконку."))
        }
        if(type==Export.APK) Caption(t("Updates use this installation’s signing key. Clearing data or uninstalling Studio loses it.",
            "Обновления подписываются ключом этой установки. Удаление Studio или очистка данных приведут к потере ключа."))
        Spacer(Modifier.height(15.dp))
        val progress=m.progress
        if(progress==null) {
            Action(t("Save","Сохранить")+" · "+if(type==Export.BATCH) "PNG" else type.name,Glyph.EXPORT,
                type==Export.JSON || m.apps.isNotEmpty()){
                when(type){
                    Export.ZIP->zip.launch("IconFlow.zip")
                    Export.MTZ->mtz.launch("IconFlow-Glass.mtz")
                    Export.APK->apk.launch("IconFlow-Glass.apk")
                    Export.BATCH->dir.launch(null)
                    else->json.launch("IconFlow.json")
                }
            }
        } else {
            LinearProgressIndicator(progress={progress.done.toFloat()/progress.total.coerceAtLeast(1)},modifier=Modifier.fillMaxWidth())
            Caption("${progress.done} / ${progress.total} · ${progress.label}")
            TextButton(onClick=m::cancelExport){ Text(t("Cancel","Отмена")) }
        }
        if(type==Export.MTZ) {
            Section("Xiaomi · Redmi · POCO")
            Caption(t("Open Themes → Profile → Themes → Import. Select the .mtz file. Open IconFlow Glass, select only Icons and tap Apply.",
                "Откройте «Темы» → «Профиль» → «Темы» → «Импорт». Выберите файл .mtz. В теме IconFlow Glass отметьте только «Значки» и нажмите «Применить»."))
            Caption(t("No Import option or third-party themes blocked? Export an APK for a compatible launcher instead.",
                "Если импорта нет или сторонние темы запрещены, экспортируйте APK для совместимого лаунчера."))
            return@Column
        }
        Section(t("Apply the pack","Как применить набор"))
        Caption(t("Install the exported APK, then choose IconFlow Glass in the icon settings of a compatible launcher such as Lawnchair, Nova or Smart Launcher.",
            "Установите созданный APK и выберите IconFlow Glass в настройках значков совместимого лаунчера, например Lawnchair, Nova или Smart Launcher."))
        Section("Samsung One UI")
        Caption(t("Choose the shape in Studio before exporting. In Good Lock → Theme Park → Icons → Create new → Iconpack, select IconFlow Glass if listed, save and apply. Availability varies by version. You can also use PNG for manual icon selection.",
            "Задайте форму в студии до экспорта. Откройте Good Lock → Theme Park → Icons → Create new → Iconpack. Если набор IconFlow Glass есть в списке, выберите, сохраните и примените его. Доступность зависит от версии. Для ручной замены можно использовать PNG."))
    }
}
