from pathlib import Path
from xml.sax.saxutils import escape
r=Path(__file__).resolve().parents[1]/'app/src/main/res'
keys=['floating_keyboard','floating_bitrate','floating_resolution','floating_fps','floating_download','floating_apply','floating_quality_reconnect','floating_quality_failed','floating_download_failed','floating_fps_value']
catalog={
'values':['Virtual keyboard','Bitrate','Resolution','Frame rate','Download a file','Apply','Briefly reconnects the video.','Unable to change quality','Download failed','%1$d FPS'],
'values-fr':['Clavier virtuel','Débit','Résolution',"Fréquence d’images",'Télécharger un fichier','Appliquer','Reconnexion vidéo brève.','Modification impossible','Échec du téléchargement','%1$d images/s'],
'values-de':['Bildschirmtastatur','Bitrate','Auflösung','Bildrate','Datei herunterladen','Anwenden','Kurze Video-Neuverbindung.','Qualität konnte nicht geändert werden','Download fehlgeschlagen','%1$d FPS'],
'values-es':['Teclado virtual','Tasa de bits','Resolución','Fotogramas por segundo','Descargar un archivo','Aplicar','Breve reconexión del vídeo.','No se pudo cambiar la calidad','Error de descarga','%1$d FPS'],
'values-it':['Tastiera virtuale','Bitrate','Risoluzione','Frequenza fotogrammi','Scarica un file','Applica','Breve riconnessione video.','Impossibile modificare la qualità','Download non riuscito','%1$d FPS'],
'values-pt':['Teclado virtual','Taxa de bits','Resolução','Taxa de fotogramas','Transferir um ficheiro','Aplicar','Breve reconexão do vídeo.','Não foi possível alterar a qualidade','Falha na transferência','%1$d FPS'],
'values-pt-rBR':['Teclado virtual','Taxa de bits','Resolução','Taxa de quadros','Baixar um arquivo','Aplicar','Breve reconexão do vídeo.','Não foi possível alterar a qualidade','Falha no download','%1$d FPS'],
'values-nl':['Virtueel toetsenbord','Bitsnelheid','Resolutie','Beeldsnelheid','Bestand downloaden','Toepassen','Korte videoherverbinding.','Kwaliteit wijzigen mislukt','Download mislukt','%1$d FPS'],
'values-pl':['Klawiatura ekranowa','Przepływność','Rozdzielczość','Liczba klatek','Pobierz plik','Zastosuj','Krótkie ponowne połączenie wideo.','Nie można zmienić jakości','Pobieranie nie powiodło się','%1$d FPS'],
'values-ru':['Экранная клавиатура','Битрейт','Разрешение','Частота кадров','Скачать файл','Применить','Краткое переподключение видео.','Не удалось изменить качество','Ошибка загрузки','%1$d кадр/с'],
'values-uk':['Екранна клавіатура','Бітрейт','Роздільність','Частота кадрів','Завантажити файл','Застосувати','Коротке перепідключення відео.','Не вдалося змінити якість','Помилка завантаження','%1$d кадр/с'],
'values-ja':['仮想キーボード','ビットレート','解像度','フレームレート','ファイルをダウンロード','適用','映像を短時間再接続します。','画質を変更できませんでした','ダウンロード失敗','%1$d FPS'],
'values-ko':['가상 키보드','비트레이트','해상도','프레임 속도','파일 다운로드','적용','영상이 잠시 다시 연결됩니다.','화질을 변경할 수 없습니다','다운로드 실패','%1$d FPS'],
'values-zh-rCN':['虚拟键盘','码率','分辨率','帧率','下载文件','应用','视频将短暂重新连接。','无法更改画质','下载失败','%1$d 帧/秒'],
'values-zh-rTW':['虛擬鍵盤','位元率','解析度','幀率','下載檔案','套用','影片將短暫重新連線。','無法變更畫質','下載失敗','%1$d 幀/秒'],
'values-tr':['Sanal klavye','Bit hızı','Çözünürlük','Kare hızı','Dosya indir','Uygula','Video kısa süreliğine yeniden bağlanır.','Kalite değiştirilemedi','İndirme başarısız','%1$d FPS'],
'values-cs':['Virtuální klávesnice','Datový tok','Rozlišení','Snímková frekvence','Stáhnout soubor','Použít','Krátké opětovné připojení videa.','Kvalitu nelze změnit','Stahování selhalo','%1$d FPS'],
'values-hu':['Virtuális billentyűzet','Bitráta','Felbontás','Képkockasebesség','Fájl letöltése','Alkalmaz','A videó rövid újracsatlakozása.','A minőség nem módosítható','Sikertelen letöltés','%1$d FPS'],
'values-ro':['Tastatură virtuală','Rată de biți','Rezoluție','Frecvența cadrelor','Descarcă un fișier','Aplică','Reconectare video scurtă.','Calitatea nu poate fi modificată','Descărcare eșuată','%1$d FPS'],
'values-bg':['Виртуална клавиатура','Битрейт','Резолюция','Кадрова честота','Изтегляне на файл','Прилагане','Кратко повторно свързване на видеото.','Качеството не може да се промени','Неуспешно изтегляне','%1$d FPS'],
'values-el':['Εικονικό πληκτρολόγιο','Ρυθμός bit','Ανάλυση','Ρυθμός καρέ','Λήψη αρχείου','Εφαρμογή','Σύντομη επανασύνδεση βίντεο.','Αδυναμία αλλαγής ποιότητας','Η λήψη απέτυχε','%1$d FPS'],
'values-in':['Keyboard virtual','Bitrate','Resolusi','Laju bingkai','Unduh berkas','Terapkan','Video tersambung ulang sebentar.','Kualitas tidak dapat diubah','Unduhan gagal','%1$d FPS'],
'values-vi':['Bàn phím ảo','Tốc độ bit','Độ phân giải','Tốc độ khung hình','Tải tệp xuống','Áp dụng','Kết nối lại video trong giây lát.','Không thể đổi chất lượng','Tải xuống thất bại','%1$d FPS'],
'values-lv':['Virtuālā tastatūra','Bitu pārraides ātrums','Izšķirtspēja','Kadru ātrums','Lejupielādēt failu','Lietot','Īsa video atkārtota savienošana.','Nevar mainīt kvalitāti','Lejupielāde neizdevās','%1$d FPS'],
'values-nb-rNO':['Skjermtastatur','Bithastighet','Oppløsning','Bildefrekvens','Last ned en fil','Bruk','Kort ny tilkobling av video.','Kunne ikke endre kvalitet','Nedlasting mislyktes','%1$d FPS'],
'values-sv':['Skärmtangentbord','Bithastighet','Upplösning','Bildfrekvens','Hämta en fil','Tillämpa','Kort återanslutning av video.','Kunde inte ändra kvalitet','Hämtningen misslyckades','%1$d FPS'],
'values-iw':['מקלדת וירטואלית','קצב סיביות','רזולוציה','קצב פריימים','הורדת קובץ','החל','חיבור הווידאו יחודש לרגע.','לא ניתן לשנות איכות','ההורדה נכשלה','%1$d FPS'],
'values-fa':['صفحه‌کلید مجازی','نرخ بیت','وضوح','نرخ فریم','بارگیری پرونده','اعمال','اتصال ویدیو برای لحظه‌ای تجدید می‌شود.','تغییر کیفیت ممکن نیست','بارگیری ناموفق بود','%1$d FPS'],
'values-ckb':['تەختەکلیلی مەجازی','ڕێژەی بیت','ڕوونی','ڕێژەی فریم','داگرتنی پەڕگە','جێبەجێکردن','ڤیدیۆ بۆ ماوەیەکی کورت پەیوەندی دەکاتەوە.','ناتوانرێت کوالیتی بگۆڕدرێت','داگرتن سەرکەوتوو نەبوو','%1$d FPS'],
'values-eo':['Ekrana klavaro','Bitrapido','Distingivo','Bildrapido','Elŝuti dosieron','Apliki','Mallonga rekonekto de video.','Ne eblas ŝanĝi kvaliton','Elŝuto malsukcesis','%1$d FPS'],
'values-ta':['மெய்நிகர் விசைப்பலகை','பிட் வீதம்','தெளிவுத்திறன்','பிரேம் வீதம்','கோப்பைப் பதிவிறக்கு','பயன்படுத்து','காணொளி சிறிது நேரம் மீண்டும் இணையும்.','தரத்தை மாற்ற முடியவில்லை','பதிவிறக்கம் தோல்வி','%1$d FPS'],
}
for directory,values in catalog.items():
    path=r/directory/'session_options_strings.xml';path.parent.mkdir(exist_ok=True)
    path.write_text('<?xml version="1.0" encoding="utf-8"?>\n<resources>\n'+''.join('    <string name="'+key+'">'+escape(value).replace("'",r"\'")+'</string>\n' for key,value in zip(keys,values))+'</resources>\n',encoding='utf-8')
ids=r/'values/floating_menu_ids.xml';s=ids.read_text('utf-8')
for id in ['floatingMicrophone','floatingMicrophoneStatus','floatingMicrophoneRetry','floatingKeyboard','floatingBitrate','floatingResolution','floatingFps','floatingTaskManager','floatingDownload','floatingBitrateSlider','floatingApplyQuality']:
    if f'name="{id}"' not in s: s=s.replace('</resources>',f'    <item name="{id}" type="id" />\n</resources>')
ids.write_text(s,encoding='utf-8')
icons={
'keyboard':'M20,5H4C2.9,5 2,5.9 2,7V17C2,18.1 2.9,19 4,19H20C21.1,19 22,18.1 22,17V7C22,5.9 21.1,5 20,5ZM4,7H6V9H4ZM8,7H10V9H8ZM12,7H14V9H12ZM16,7H18V9H16ZM4,11H6V13H4ZM8,11H10V13H8ZM12,11H14V13H12ZM16,11H20V13H16ZM7,15H17V17H7Z',
'quality':'M3,17H7V21H3ZM10,10H14V21H10ZM17,3H21V21H17Z',
'resolution':'M3,4H21V18H13V20H17V22H7V20H11V18H3ZM5,6V16H19V6Z',
'fps':'M12,2A10,10 0,1 0,22 12A10,10 0,0 0,12 2ZM12,4A8,8 0,1 1,4 12A8,8 0,0 1,12 4ZM11,6H13V11.5L17,14L16,15.7L11,12.5Z',
'download':'M11,3H13V12L17,8L18.4,9.4L12,15.8L5.6,9.4L7,8L11,12ZM4,17H6V20H18V17H20V22H4Z'}
for name,path in icons.items():
    (r/'drawable'/f'ic_floating_{name}.xml').write_text(f'<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24"><path android:fillColor="#FFFFFFFF" android:pathData="{path}" /></vector>\n',encoding='utf-8')
print('31 languages, menu IDs and icons ready')
