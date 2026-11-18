from pathlib import Path
root=Path(__file__).resolve().parents[1];server=root.parent/'vibeshine-microphone'
def replace(path,old,new):
    text=path.read_text('utf-8');assert old in text,(path,old[:80]);path.write_text(text.replace(old,new,1),encoding='utf-8')
replace(root/'app/src/main/java/com/limelight/Game.java','if (!permissions.isEmpty()) { requestPermissions','if (Build.VERSION.SDK_INT>=23 && !permissions.isEmpty()) { requestPermissions')
replace(server/'src/nvhttp.h','  bool set_client_sleep_allowed(std::string_view uuid, bool allowed);','  bool set_client_sleep_allowed(std::string_view uuid, bool allowed);\n  bool set_client_file_download(std::string_view uuid, bool allowed);')
replace(server/'src/nvhttp.cpp','      named_cert_node["perm"] = named_cert.apollo_permissions;','      named_cert_node["perm"] = named_cert.apollo_permissions;\n      named_cert_node["allow_file_download"] = client_permissions::any(named_cert.apollo_permissions,client_permissions::file_download);')
replace(server/'src/nvhttp.cpp','  bool set_client_hdr_profile(','''  bool set_client_file_download(std::string_view uuid,bool allowed) {
    bool updated=false;
    {
      std::lock_guard<std::mutex> lock(client_mutex);
      for(auto &client:client_root.named_devices) if(client.uuid==uuid) {
        if(allowed) client.apollo_permissions|=client_permissions::file_download;
        else client.apollo_permissions&=~client_permissions::file_download;
        updated=true;break;
      }
    }
    if(updated) save_state();return updated;
  }

  bool set_client_hdr_profile(''')
replace(server/'src/confighttp.cpp','      const bool has_device_fields =','      const bool has_device_fields =\n        input_tree.contains("allow_file_download") ||')
replace(server/'src/confighttp.cpp','      const std::string name = input_tree.value("name", "");','''      if(input_tree.contains("allow_file_download")) {
        if(!input_tree["allow_file_download"].is_boolean()) {bad_request(response,request,"allow_file_download must be a boolean");return;}
        if(!nvhttp::set_client_file_download(uuid,input_tree["allow_file_download"].get<bool>())) {output_tree["status"]=false;send_response(response,output_tree);return;}
        if(input_tree.size()==2) {output_tree["status"]=true;send_response(response,output_tree);return;}
      }
      const std::string name = input_tree.value("name", "");''')
web=server/'src_assets/common/assets/web'
for old,new in [('  allow_sleep?: boolean;','  allow_sleep?: boolean;\n  allow_file_download?: boolean;'),('    allow_sleep: raw.allow_sleep === true,','    allow_sleep: raw.allow_sleep === true,\n    allow_file_download: raw.allow_file_download === true,'),('    allowSleep: device.allow_sleep === true,','    allowSleep: device.allow_sleep === true,\n    allowFileDownload: device.allow_file_download === true,'),('    allow_sleep: draft.allowSleep,','    allow_sleep: draft.allowSleep,\n    allow_file_download: draft.allowFileDownload === true,'),("  'allowSleep',","  'allowSleep',\n  'allowFileDownload',")]: replace(web/'views/DevicesView.vue',old,new)
replace(web/'components/devices/ClientSettingsEditor.vue','  allowSleep: boolean;','  allowSleep: boolean;\n  allowFileDownload?: boolean;')
replace(web/'components/devices/ClientSettingsEditor.vue','      <div class="vs-settings-group">','''      <div class="vs-settings-group">
        <SettingRow class="client-setting-row--switch" :label="t('clients.allow_file_download', 'File downloads')" :control-id="`${controlIdPrefix}-allow-files`">
          <label class="vs-switch">
            <input :id="`${controlIdPrefix}-allow-files`" v-model="draft.allowFileDownload" type="checkbox" :disabled="busy" />
            <span class="vs-switch__track" aria-hidden="true" />
            <span class="vs-sr-only">{{ t('clients.allow_file_download', 'File downloads') }}</span>
          </label>
        </SettingRow>''')
replace(server/'src/host_file.h','#include <atomic>','#include <atomic>\n#include <cstdint>\n#include <cstring>')
replace(server/'src/host_file.h','  auto attributes_cleanup=std::unique_ptr<void,decltype(&DeleteProcThreadAttributeList)>(startup.lpAttributeList,DeleteProcThreadAttributeList);','  struct attributes_guard {LPPROC_THREAD_ATTRIBUTE_LIST list;~attributes_guard(){DeleteProcThreadAttributeList(list);}} attributes_cleanup{startup.lpAttributeList};')
# Keep Windows-only types out of other platform builds.
replace(server/'src/host_file.h','  bool read(uint64_t offset,char *buffer,DWORD count,DWORD &received) {','  bool read(uint64_t offset,char *buffer,uint32_t count,uint32_t &received) {')
replace(server/'src/host_file.h','    return file!=INVALID_HANDLE_VALUE && SetFilePointerEx(file,position,nullptr,FILE_BEGIN) && ReadFile(file,buffer,count,&received,nullptr);','    DWORD bytes=0;\n    bool ok=file!=INVALID_HANDLE_VALUE && SetFilePointerEx(file,position,nullptr,FILE_BEGIN) && ReadFile(file,buffer,count,&bytes,nullptr);\n    received=bytes;return ok;')
replace(server/'src/nvhttp.cpp','char buffer[128*1024];DWORD received=0;','char buffer[128*1024];uint32_t received=0;')
print('Download permission is independently editable; existing masks remain untouched')
