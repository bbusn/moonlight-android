from pathlib import Path
from xml.sax.saxutils import escape
r=Path(__file__).resolve().parents[1]/'app/src/main/res'
values='''values|Allow file downloads for this client in Vibeshine.
values-fr|Autoriser les téléchargements pour ce client dans Vibeshine.
values-de|Dateidownloads für diesen Client in Vibeshine erlauben.
values-es|Permite descargar archivos para este cliente en Vibeshine.
values-it|Consenti i download per questo client in Vibeshine.
values-pt|Permita transferências para este cliente no Vibeshine.
values-pt-rBR|Permita downloads para este cliente no Vibeshine.
values-nl|Sta downloads voor deze client toe in Vibeshine.
values-pl|Zezwól na pobieranie plików dla tego klienta w Vibeshine.
values-ru|Разрешите загрузку файлов для этого клиента в Vibeshine.
values-uk|Дозвольте завантаження файлів для цього клієнта у Vibeshine.
values-ja|Vibeshine でこのクライアントのダウンロードを許可してください。
values-ko|Vibeshine에서 이 클라이언트의 파일 다운로드를 허용하세요.
values-zh-rCN|请在 Vibeshine 中允许此客户端下载文件。
values-zh-rTW|請在 Vibeshine 中允許此用戶端下載檔案。
values-tr|Vibeshine içinde bu istemci için dosya indirmeye izin verin.
values-cs|Povolte tomuto klientovi stahování souborů ve Vibeshine.
values-hu|Engedélyezze a fájlletöltést ennél az ügyfélnél a Vibeshine-ban.
values-ro|Permiteți descărcarea fișierelor pentru acest client în Vibeshine.
values-bg|Разрешете изтеглянето на файлове за този клиент във Vibeshine.
values-el|Επιτρέψτε λήψεις αρχείων για αυτόν τον πελάτη στο Vibeshine.
values-in|Izinkan unduhan berkas untuk klien ini di Vibeshine.
values-vi|Cho phép tải tệp cho máy khách này trong Vibeshine.
values-lv|Atļaujiet šim klientam lejupielādēt failus Vibeshine.
values-nb-rNO|Tillat filnedlastinger for denne klienten i Vibeshine.
values-sv|Tillåt filhämtningar för den här klienten i Vibeshine.
values-iw|יש לאפשר הורדת קבצים ללקוח הזה ב־Vibeshine.
values-fa|بارگیری پرونده را برای این کارخواه در Vibeshine مجاز کنید.
values-ckb|لە Vibeshine دا ڕێگە بە داگرتنی پەڕگە بۆ ئەم کڕیارە بدە.
values-eo|Permesu dosierelŝutojn por ĉi tiu kliento en Vibeshine.
values-ta|Vibeshine இல் இந்தக் கிளையண்டுக்கு கோப்புப் பதிவிறக்கங்களை அனுமதிக்கவும்.'''
for line in values.splitlines():
    locale,text=line.split('|',1);path=r/locale/'session_options_strings.xml'
    data=path.read_text('utf-8')
    if 'name="floating_download_permission"' not in data:
        data=data.replace('</resources>','    <string name="floating_download_permission">'+escape(text).replace("'",r"\'")+'</string>\n</resources>')
        path.write_text(data,encoding='utf-8')
