// SPDX-License-Identifier: GPL-3.0-or-later
// unica-konabess: on-demand root helper for the KonaBess Next system app.
// Started by init (sys.unica.konabess.request). No shell, networking, Binder or
// dynamic code. Only /dev/block/sda28 (vendor_boot) is ever written, and only
// with GPU tables decoded and validated from the app's candidate image.
#include "rebuild.h"
#include <cerrno>
#include <cstdio>
#include <cstdlib>
#include <dirent.h>
#include <fcntl.h>
#include <iostream>
#include <set>
#include <sstream>
#include <sys/file.h>
#include <sys/ioctl.h>
#include <sys/stat.h>
#include <sys/statvfs.h>
#include <linux/fs.h>
#include <unistd.h>
#if !defined(KONABESS_RECOVERY) && !defined(KONABESS_TEST)
#include <sys/system_properties.h>
#endif
using namespace gpu;
extern "C" void* avb_memcpy(void* a,const void* b,size_t n){return memcpy(a,b,n);}
extern "C" void* avb_memset(void* a,int v,size_t n){return memset(a,v,n);}
namespace {
#ifdef KONABESS_TEST
std::string BASE,IPC,PARTITION,LEGACY;
int failWrites=0;
#else
const std::string BASE="/cache/unica-konabess/",IPC="/data/misc/unica_konabess/";
// Backup tree of the removed Settings "GPU Tuning" (relabelled for this helper by the rc).
const std::string LEGACY="/cache/unica-gpu";
#endif
const char* const BLOCK="/dev/block/sda28";
const std::string DEVFREQ="/sys/class/kgsl/kgsl-3d0/devfreq/";
[[maybe_unused]] constexpr uid_t SYSTEM_UID=1000;
struct FD {int n;explicit FD(int fd):n(fd){require(n>=0,"Cannot open protected file or partition");}~FD(){close(n);}operator int()const{return n;}};
Bytes read(const std::string& path,size_t max){FD f(open(path.c_str(),O_RDONLY|O_CLOEXEC|O_NOFOLLOW));Bytes b;std::array<uint8_t,65536> chunk;ssize_t n;while((n=::read(f,chunk.data(),chunk.size()))>0){require(b.size()+n<=max,"Input too large");b.insert(b.end(),chunk.begin(),chunk.begin()+n);}require(n==0,"Read failed");return b;}
std::string text(const std::string& p,size_t max=4096){auto b=read(p,max);return std::string(b.begin(),b.end());}
Bytes bytes(const std::string& s){return Bytes(s.begin(),s.end());}
bool exists(const std::string& p){struct stat s;return lstat(p.c_str(),&s)==0;}
void syncdir(const std::string& p){FD f(open(p.c_str(),O_RDONLY|O_DIRECTORY|O_CLOEXEC|O_NOFOLLOW));require(fsync(f)==0,"Directory sync failed");}
void writeall(int fd,const uint8_t* p,size_t size){while(size){ssize_t n=::write(fd,p,size);if(n<0&&errno==EINTR)continue;require(n>0,"Write failed; keep the rollback ZIP and restore from recovery");p+=n;size-=n;}}
void atomic(const std::string& path,const Bytes& b,mode_t mode=0640){
 std::string tmp=path+".tmp";{FD f(open(tmp.c_str(),O_WRONLY|O_CREAT|O_TRUNC|O_CLOEXEC|O_NOFOLLOW,mode));require(fchmod(f,mode)==0,"Cannot protect file");writeall(f,b.data(),b.size());require(fsync(f)==0,"File sync failed");}
 require(rename(tmp.c_str(),path.c_str())==0,"Atomic rename failed");syncdir(path.substr(0,path.find_last_of('/')));
}
void atomic(const std::string& p,const std::string& s){atomic(p,bytes(s));}
void removefile(const std::string& p){if(unlink(p.c_str())!=0)require(errno==ENOENT,"Cannot clear transaction state");syncdir(p.substr(0,p.find_last_of('/')));}
std::string resolved(const char* p){char out[4096];require(realpath(p,out)!=nullptr,"Missing partition mapping");return out;}
Bytes current(){
#ifdef KONABESS_TEST
 return read(PARTITION,IMAGE_SIZE);
#else
 require(resolved("/dev/block/bootdevice/by-name/vendor_boot")==BLOCK,"Unsupported vendor_boot partition mapping");
 FD f(open(BLOCK,O_RDONLY|O_CLOEXEC|O_NOFOLLOW));struct stat s;uint64_t size=0;require(fstat(f,&s)==0&&S_ISBLK(s.st_mode)&&ioctl(f,BLKGETSIZE64,&size)==0&&size==IMAGE_SIZE,"Wrong vendor_boot partition");return read(BLOCK,IMAGE_SIZE);
#endif
}
void flash(const Bytes& b){
 require(b.size()==IMAGE_SIZE,"Wrong image size");
#ifdef KONABESS_TEST
 if(failWrites>0){--failWrites;auto partial=current();std::copy(b.begin(),b.begin()+IMAGE_SIZE/2,partial.begin());atomic(PARTITION,partial);throw std::runtime_error("Injected interrupted write");}
 atomic(PARTITION,b);return;
#else
 require(resolved("/dev/block/bootdevice/by-name/vendor_boot")==BLOCK,"Unsupported vendor_boot partition mapping");
 FD f(open(BLOCK,O_WRONLY|O_CLOEXEC|O_NOFOLLOW));struct stat s;uint64_t size=0;require(fstat(f,&s)==0&&S_ISBLK(s.st_mode)&&ioctl(f,BLKGETSIZE64,&size)==0&&size==IMAGE_SIZE,"Wrong vendor_boot partition");
 writeall(f,b.data(),b.size());require(fsync(f)==0,"Partition flush failed; restore the rollback ZIP in recovery");require(sha(current())==sha(b),"Partition verification failed; restore the rollback ZIP in recovery");
#endif
}
std::string quote(const std::string& s){std::string r="\"";for(unsigned char c:s){if(c=='"'||c=='\\'){r+='\\';r+=c;}else if(c>=32&&c<127)r+=c;else r+=' ';}return r+'"';}
bool hashString(const std::string& s){return s.size()==64&&s.find_first_not_of("0123456789abcdef")==std::string::npos;}
// Same firmware: identical vendor ramdisk, DTBs 1-3, ramdisk table and bootconfig.
// A backup is only ever restored onto the firmware it was taken from.
bool sameFirmware(const Bytes& a,const Bytes& b){
 try{auto x=inspect(a),y=inspect(b);if(x.l.dtb!=y.l.dtb||!std::equal(a.begin()+4096,a.begin()+x.l.dtb,b.begin()+4096))return false;
  for(size_t i=1;i<x.d.size();i++)if(!std::equal(a.begin()+x.d[i].offset,a.begin()+x.d[i].offset+x.d[i].size,b.begin()+y.d[i].offset,b.begin()+y.d[i].offset+y.d[i].size))return false;
  return x.l.tableSize==y.l.tableSize&&x.l.bootconfigSize==y.l.bootconfigSize&&std::equal(a.begin()+x.l.table,a.begin()+x.l.table+x.l.tableSize,b.begin()+y.l.table)&&std::equal(a.begin()+x.l.bootconfig,a.begin()+x.l.bootconfig+x.l.bootconfigSize,b.begin()+y.l.bootconfig);
 }catch(const std::exception&){return false;}
}
void recover(){
 const std::string dir="/tmp/unica-konabess-rollback/";auto b=read(dir+"original.img",IMAGE_SIZE);auto expected=text(dir+"original.sha256",64);
 require(hashString(expected)&&sha(b)==expected,"Rollback image checksum mismatch");require(isStock(b),"Rollback image must have the stock GPU tables");
 // A recovery restore is an explicit user action, never an init/boot action.
 auto live=current();require(std::equal(b.begin()+4096,b.begin()+layout(b).dtb,live.begin()+4096),"Recovery image belongs to different vendor_boot firmware; flash matching stock firmware instead");
 flash(b);puts("Original vendor_boot restored and verified. Reboot manually.");
}
#ifndef KONABESS_RECOVERY
std::string prop(const char* name){
#ifdef KONABESS_TEST
 (void)name;return "dm3q";
#else
 char v[PROP_VALUE_MAX]={};__system_property_get(name,v);return v;
#endif
}
// Running device tree must be the one we edit (DTB 0, Kalama v2).
Bytes runningDt(const std::string& name,size_t max){
#ifdef KONABESS_TEST
 (void)max;if(name=="model")return bytes(std::string("Qualcomm Technologies, Inc. Kalama v2 SoC")+'\0');
 if(name=="compatible")return bytes(std::string("qcom,kalama")+'\0'+"qcom,kalama-mtp"+'\0');
 return Bytes{0,0,2,7,0,2,0,0};
#else
 return read("/sys/firmware/devicetree/base/"+name,max);
#endif
}
std::string socinfo(const std::string& name){
#ifdef KONABESS_TEST
 return name=="soc_id"?"519":"2.0";
#else
 auto s=text("/sys/devices/soc0/"+name,64);while(!s.empty()&&(s.back()=='\n'||s.back()==' '))s.pop_back();return s;
#endif
}
void verifyEnvironment(const Bytes& live){
 require(prop("ro.product.vendor.device")=="dm3q","KonaBess helper supports dm3q only");
#ifndef KONABESS_TEST
 require(resolved("/dev/block/bootdevice/by-name/vbmeta")=="/dev/block/sde20","Unsupported vbmeta mapping");
 FD fd(open("/dev/block/sde20",O_RDONLY|O_CLOEXEC|O_NOFOLLOW));Bytes header(256);require(pread(fd,header.data(),header.size(),0)==256,"Cannot read raw vbmeta");
 require(std::memcmp(header.data(),"AVB0",4)==0&&(be(header,120)&2),"Raw vbmeta verification must already be disabled; this helper never changes it");
 verifyDriver(read("/vendor_dlkm/lib/modules/msm_kgsl.ko",8*1024*1024));
#endif
 // The running tree's qcom,msm-id lists every variant (Samsung's overlay merges
 // them) and its model is the board's, so use the kernel socinfo instead:
 // soc_id/revision must be DTB 0's single <id version> (Kalama 0x207, v2.0).
 auto base=inspect(live).base;auto id=::gpu::prop(base.root,"qcom,msm-id");
 require(id&&id->size()==8,"DTB 0 has no single qcom,msm-id entry");
 auto soc=socinfo("soc_id"),rev=socinfo("revision");auto dot=rev.find('.');
 require(soc==std::to_string(be(*id,0))&&dot!=std::string::npos&&rev.substr(0,dot)==std::to_string(be(*id,4)>>16)&&rev.substr(dot+1)==std::to_string(be(*id,4)>>8&255),
  "Running SoC ("+soc+" rev "+rev+") is not DTB 0's; refusing to edit a device tree this phone does not boot");
}
// Standard ZIP32, STORE entries. Recovery unzip verifies each CRC before use.
void zip16(Bytes& b,uint16_t v){b.push_back(v&255);b.push_back(v>>8);}
void zip32(Bytes& b,uint32_t v){zip16(b,v&65535);zip16(b,v>>16);}
void rollbackZip(const Bytes& image){
 const std::string script=R"(#!/sbin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
OUTFD="$2"
ui_print() { echo "ui_print $*" > "/proc/self/fd/$OUTFD"; echo ui_print > "/proc/self/fd/$OUTFD"; }
ui_print 'UN1CA KonaBess rollback: restore the original stock vendor_boot.'
mkdir -p /tmp/unica-konabess-rollback || exit 1
unzip -o "$3" original.img original.sha256 restore -d /tmp/unica-konabess-rollback || exit 1
chmod 0700 /tmp/unica-konabess-rollback/restore || exit 1
/tmp/unica-konabess-rollback/restore || { ui_print 'Restore failed. Stay in recovery and flash matching stock firmware.'; exit 1; }
ui_print 'Original image restored and verified. Reboot manually.'
exit 0
)";
 std::vector<std::pair<std::string,Bytes>> entries;
 entries.emplace_back("META-INF/com/google/android/update-binary",bytes(script));entries.emplace_back("META-INF/com/google/android/updater-script",bytes("# UN1CA KonaBess rollback\n"));
 entries.emplace_back("original.sha256",bytes(sha(image)));
#ifdef KONABESS_TEST
 entries.emplace_back("restore",bytes("TEST RECOVERY EXECUTABLE"));
#else
 entries.emplace_back("restore",read("/system/etc/unica/konabess/restore",8*1024*1024));
#endif
 entries.emplace_back("original.img",image);
 const std::string dst=BASE+"rollback.zip",tmp=dst+".tmp";Bytes central;uint32_t pos=0;uint16_t count=0;AvbSHA256Ctx expected;avb_sha256_init(&expected);
 auto emit=[&](int fd,const Bytes& b){writeall(fd,b.data(),b.size());avb_sha256_update(&expected,b.data(),b.size());};
 {FD f(open(tmp.c_str(),O_WRONLY|O_CREAT|O_TRUNC|O_CLOEXEC|O_NOFOLLOW,0640));require(fchmod(f,0640)==0,"Cannot protect rollback ZIP");
 for(auto& e:entries){Bytes h;auto name=bytes(e.first);uint32_t crc=crc32(e.second),size=e.second.size();zip32(h,0x04034b50);zip16(h,20);zip16(h,0);zip16(h,0);zip16(h,0);zip16(h,0);zip32(h,crc);zip32(h,size);zip32(h,size);zip16(h,name.size());zip16(h,0);h.insert(h.end(),name.begin(),name.end());emit(f,h);emit(f,e.second);
  zip32(central,0x02014b50);zip16(central,20);zip16(central,20);for(int i=0;i<4;i++)zip16(central,0);zip32(central,crc);zip32(central,size);zip32(central,size);zip16(central,name.size());for(int i=0;i<4;i++)zip16(central,0);zip32(central,0);zip32(central,pos);central.insert(central.end(),name.begin(),name.end());pos+=h.size()+size;count++;
 }
 emit(f,central);Bytes end;zip32(end,0x06054b50);zip16(end,0);zip16(end,0);zip16(end,count);zip16(end,count);zip32(end,central.size());zip32(end,pos);zip16(end,0);emit(f,end);require(fsync(f)==0,"Rollback ZIP sync failed");}
 require(rename(tmp.c_str(),dst.c_str())==0,"Cannot commit rollback ZIP");syncdir(BASE);auto z=read(dst,IMAGE_SIZE+10*1024*1024);auto d=digest(z);require(std::equal(d.begin(),d.end(),avb_sha256_final(&expected)),"Rollback ZIP readback failed");atomic(BASE+"rollback.sha256",sha(z));
}
uint64_t available(const std::string& path){struct statvfs fs;require(statvfs(path.c_str(),&fs)==0,"Backup storage unavailable");return uint64_t(fs.f_bavail)*fs.f_frsize;}
bool hasBackup(){return exists(BASE+"original.img")&&exists(BASE+"original.sha256");}
Bytes original(){auto b=read(BASE+"original.img",IMAGE_SIZE);require(text(BASE+"original.sha256",64)==sha(b),"Original backup checksum mismatch; keep /cache/unica-konabess for recovery");require(isStock(b),"Original backup lost its stock GPU tables");return b;}
bool rollbackReady(){if(!exists(BASE+"rollback.zip")||!exists(BASE+"rollback.sha256"))return false;auto h=text(BASE+"rollback.sha256",64);return hashString(h)&&sha(read(BASE+"rollback.zip",IMAGE_SIZE+10*1024*1024))==h;}
std::string appliedHash(){return exists(BASE+"applied.sha256")?text(BASE+"applied.sha256",64):"";}
// Remove a directory tree without following symlinks (best effort, bounded depth).
void purge(int parent,const char* name,int depth){
 int fd=openat(parent,name,O_RDONLY|O_DIRECTORY|O_NOFOLLOW|O_CLOEXEC);
 if(fd>=0){
  std::vector<std::string> names;
  if(DIR* d=fdopendir(fd)){while(auto e=readdir(d))if(strcmp(e->d_name,".")&&strcmp(e->d_name,".."))names.push_back(e->d_name);
   for(auto& n:names){struct stat s;if(fstatat(fd,n.c_str(),&s,AT_SYMLINK_NOFOLLOW)!=0)continue;
    if(S_ISDIR(s.st_mode)){if(depth<8)purge(fd,n.c_str(),depth+1);}else unlinkat(fd,n.c_str(),0);}
   closedir(d);}
  else close(fd);
 }
 unlinkat(parent,name,AT_REMOVEDIR);
}
// A new backup replaces the old one: the previous backup set and the legacy GPU
// Tuning tree are not kept. Only reached with a stock live vendor_boot and no
// pending write, so the partition itself stays a valid baseline throughout.
void flushBackups(){
 require(!exists(BASE+"writing"),"An interrupted vendor_boot write is pending. Restore before continuing");
 for(auto n:{"original.img","original.sha256","rollback.zip","rollback.sha256","applied.sha256","candidate.img"}){
  removefile(BASE+n);removefile(BASE+n+".tmp");
 }
 if(exists(LEGACY))purge(AT_FDCWD,LEGACY.c_str(),0);
}
void writeBackup(const Bytes& image){
 flushBackups();
 require(available(BASE)>3*uint64_t(IMAGE_SIZE)+64*1024*1024,"Insufficient /cache space for the vendor_boot backup, rollback ZIP and a transaction");
 atomic(BASE+"original.img",image);atomic(BASE+"original.sha256",sha(image));removefile(BASE+"applied.sha256");rollbackZip(image);
 require(sha(read(BASE+"original.img",IMAGE_SIZE))==sha(image),"Backup readback failed");
}
// Keep a verified stock backup for the firmware currently installed.
void ensureBackup(const Bytes& live){
 require(!exists(BASE+"writing"),"An interrupted vendor_boot write is pending. Restore before continuing");
 if(!hasBackup()){require(isStock(live),"Current vendor_boot does not have the stock GPU tables and no backup exists. Flash the stock vendor_boot first");writeBackup(live);return;}
 auto b=original();auto h=sha(live);
 if(h==sha(b)||h==appliedHash()){if(!rollbackReady())rollbackZip(b);return;}
 // A ROM or firmware update installed a new stock vendor_boot: back that up instead.
 if(isStock(live)){writeBackup(live);return;}
 throw std::runtime_error("vendor_boot was changed outside KonaBess and is not stock. Flash the stock vendor_boot or the rollback ZIP first");
}
void transact(const Bytes& live,const Bytes& target){
 atomic(BASE+"candidate.img",target);require(sha(read(BASE+"candidate.img",IMAGE_SIZE))==sha(target),"Candidate readback failed");
 require(sha(current())==sha(live),"Partition changed during preparation; nothing written");
 atomic(BASE+"writing",sha(live)+" "+sha(target));
 try{flash(target);}
 catch(...){try{flash(original());removefile(BASE+"writing");}catch(...){}throw;}
 auto b=original();if(sha(target)==sha(b))removefile(BASE+"applied.sha256");else atomic(BASE+"applied.sha256",sha(target));
 removefile(BASE+"writing");removefile(BASE+"candidate.img");
}
std::string list(const Bytes& value){std::string r="[";size_t s=0;bool first=true;for(size_t i=0;i<=value.size();i++)if(i==value.size()||value[i]==0){if(i>s){if(!first)r+=',';r+=quote(std::string(value.begin()+s,value.begin()+i));first=false;}s=i+1;}return r+"]";}
std::string info(){
 auto model=runningDt("model",256);while(!model.empty()&&model.back()==0)model.pop_back();
 return "{\"ok\":true,\"device\":"+quote(prop("ro.product.vendor.device"))+",\"partitionSize\":"+std::to_string(IMAGE_SIZE)+",\"model\":"+quote(std::string(model.begin(),model.end()))+",\"compatible\":"+list(runningDt("compatible",1024))+"}";
}
std::string status(const Bytes& live){
 auto h=sha(live);bool backup=hasBackup(),interrupted=exists(BASE+"writing");std::string bins="null",error;bool stock=false;
 try{auto i=inspect(live);bins=summary(i.bins);stock=sameBins(i.bins,stockBins());}catch(const std::exception& e){error=e.what();}
 std::string originalHash=backup?text(BASE+"original.sha256",64):"";
 return "{\"ok\":true,\"currentHash\":"+quote(h)+",\"stock\":"+(stock?"true":"false")+",\"bins\":"+bins+",\"backup\":"+(backup?"true":"false")+",\"original\":"+(backup&&h==originalHash?"true":"false")
  +",\"applied\":"+(h==appliedHash()?"true":"false")+",\"interrupted\":"+(interrupted?"true":"false")+",\"rollbackZip\":"+quote(rollbackReady()?BASE+"rollback.zip":"")+",\"imageError\":"+quote(error)+"}";
}
// Fixed devfreq/thermal nodes for KonaBess' stability test. No other sysfs access.
bool readable(const std::string& p){
 static const std::set<std::string> fixed={DEVFREQ+"available_frequencies",DEVFREQ+"available_governors",DEVFREQ+"cur_freq",DEVFREQ+"target_freq",DEVFREQ+"governor",DEVFREQ+"min_freq",DEVFREQ+"max_freq",
  "/sys/class/kgsl/kgsl-3d0/gpu_available_frequencies","/sys/class/kgsl/kgsl-3d0/frequencies","/sys/class/kgsl/kgsl-3d0/available_frequencies","/sys/class/kgsl/kgsl-3d0/gpuclk","/sys/class/kgsl/kgsl-3d0/clock_mhz",
  "/sys/class/kgsl/kgsl-3d0/gpubusy","/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage","/sys/class/kgsl/kgsl-3d0/temp","/sys/class/kgsl/kgsl-3d0/max_gpuclk"};
 if(fixed.count(p))return true;
 const std::string zone="/sys/class/thermal/thermal_zone",temp="/temp";
 if(p.compare(0,zone.size(),zone)!=0||p.size()<=zone.size()+temp.size()||p.compare(p.size()-temp.size(),temp.size(),temp)!=0)return false;
 auto n=p.substr(zone.size(),p.size()-zone.size()-temp.size());return !n.empty()&&n.size()<=3&&n.find_first_not_of("0123456789")==std::string::npos;
}
std::string sysfs(const std::string& p){auto s=text(p,4096);while(!s.empty()&&(s.back()=='\n'||s.back()==' '))s.pop_back();return s;}
std::vector<std::string> words(const std::string& s){std::istringstream in(s);std::vector<std::string> out;std::string w;while(in>>w)out.push_back(w);return out;}
void setDevfreq(const std::string& field,const std::string& value){
 require(field=="governor"||field=="min_freq"||field=="max_freq","Unsupported devfreq control");
 auto allowed=words(sysfs(DEVFREQ+(field=="governor"?"available_governors":"available_frequencies")));
 require(std::find(allowed.begin(),allowed.end(),value)!=allowed.end(),"Value is not offered by the GPU devfreq driver");
 FD f(open((DEVFREQ+field).c_str(),O_WRONLY|O_CLOEXEC|O_NOFOLLOW));auto b=bytes(value+"\n");writeall(f,b.data(),b.size());
}
void respond(const std::string& id,const std::string& result){atomic(IPC+"responses/response.json","{\"id\":"+quote(id)+",\"result\":"+result+"}");}
int service(){
 FD lock(open((BASE+"lock").c_str(),O_RDWR|O_CREAT|O_CLOEXEC|O_NOFOLLOW,0600));if(flock(lock,LOCK_EX|LOCK_NB)!=0)return 0;
 std::string id;try{
  const auto request=IPC+"requests/request";struct stat st;
  require(lstat(request.c_str(),&st)==0&&S_ISREG(st.st_mode),"Missing request");
#ifndef KONABESS_TEST
  require(st.st_uid==SYSTEM_UID,"Request is not from the KonaBess system app");
#endif
  auto args=words(text(request,8192));require(args.size()>=2,"Incomplete request");id=args[0];
  require(id.size()==36&&id.find_first_not_of("0123456789abcdef-")==std::string::npos,"Invalid request identifier");
  // Retriggering a timed-out request must never repeat a partition write.
  if(exists(IPC+"responses/response.json")&&text(IPC+"responses/response.json",1<<20).find("\"id\":"+quote(id))!=std::string::npos)return 0;
  const std::string op=args[1];
  if(op!="dump")removefile(IPC+"responses/vendor_boot.img");
  if(op=="info"){require(args.size()==2,"Bad info request");respond(id,info());return 0;}
  // Batched for the 1 Hz stability sampler. Unlisted or unreadable nodes read as null.
  if(op=="read"){require(args.size()>=3&&args.size()<=10,"Bad read request");std::string r="{\"ok\":true,\"values\":[";
   for(size_t i=2;i<args.size();i++){if(i>2)r+=',';std::string v="null";if(readable(args[i]))try{v=quote(sysfs(args[i]));}catch(const std::exception&){}r+=v;}
   respond(id,r+"]}");return 0;}
  // Applied in order (governor, then min/max), like KonaBess' own echo sequence.
  if(op=="set"){require(args.size()>=4&&args.size()%2==0&&args.size()<=8,"Bad devfreq request");for(size_t i=2;i<args.size();i+=2)setDevfreq(args[i],args[i+1]);respond(id,"{\"ok\":true}");return 0;}
  auto live=current();verifyEnvironment(live);
  if(op=="status"){require(args.size()==2,"Bad status request");respond(id,status(live));return 0;}
  if(op=="dump"){
   require(args.size()==2,"Bad dump request");std::string note;
   // Back up the first stock image KonaBess sees; viewing never depends on it.
   try{ensureBackup(live);}catch(const std::exception& e){note=e.what();}
   atomic(IPC+"responses/vendor_boot.img",live);
   auto s=status(live);s.pop_back();respond(id,s+",\"dump\":"+quote(IPC+"responses/vendor_boot.img")+",\"backupNote\":"+quote(note)+"}");return 0;
  }
  if(op=="apply"){
   require(args.size()==2,"Bad apply request");ensureBackup(live);
   const auto path=IPC+"requests/candidate.img";struct stat cs;require(lstat(path.c_str(),&cs)==0&&S_ISREG(cs.st_mode),"Missing candidate image");
#ifndef KONABESS_TEST
   require(cs.st_uid==SYSTEM_UID,"Candidate is not from the KonaBess system app");
#endif
   auto candidate=read(path,IMAGE_SIZE);auto b=original();std::string mode,ignored;
   auto cd=otherDtbs(live,inspect(live),candidate);auto cf=parseFdt(candidate,cd[0]);capabilities(cf);
   if(sameBins(binsOf(candidate,cf),stockBins())){
    // Stock tables requested: restore the exact original, Samsung signature included.
    require(sameFirmware(live,b),"Backup belongs to different firmware; flash matching stock firmware manually");
    require(sha(live)!=sha(b),"vendor_boot already has the stock GPU tables");transact(live,b);mode="restore";
   }else{auto p=plan(live,candidate);transact(live,p.target);mode=p.mode;ignored=p.ignored;}
   removefile(path);auto s=status(current());s.pop_back();respond(id,s+",\"mode\":"+quote(mode)+",\"ignored\":"+quote(ignored)+",\"reboot\":true}");return 0;
  }
  if(op=="restore"){
   require(args.size()==2,"Bad restore request");require(hasBackup(),"No vendor_boot backup exists");auto b=original();
   require(exists(BASE+"writing")||sha(live)==appliedHash()||sameFirmware(live,b),"Backup belongs to different firmware; flash matching stock firmware manually");
   if(sha(live)!=sha(b)){removefile(BASE+"writing");transact(live,b);}else removefile(BASE+"writing");
   auto s=status(current());s.pop_back();respond(id,s+",\"reboot\":true}");return 0;
  }
  throw std::runtime_error("Unknown KonaBess helper operation");
 }catch(const std::exception& e){if(id.size()==36)try{respond(id,"{\"error\":"+quote(e.what())+"}");}catch(...){}return 1;}
}
#endif
}
#ifdef KONABESS_TEST
// Host test: full request flow against a partition file.
static void put(const std::string& p,const Bytes& b){atomic(p,b);}
static std::string call(const std::string& op,int expect=0){static int n=0;char id[37];snprintf(id,sizeof id,"00000000-0000-0000-0000-%012d",++n);
 atomic(IPC+"requests/request",std::string(id)+" "+op+"\n");int rc=service();auto r=text(IPC+"responses/response.json",1<<20);
 require(r.find(id)!=std::string::npos,"no response for "+op);require(rc==expect,"unexpected status for "+op+": "+r);return r;}
static void has(const std::string& r,const std::string& needle){require(r.find(needle)!=std::string::npos,"missing "+needle+" in "+r);}
int main(int argc,char** argv){try{
 require(argc==4,"usage: worker-test stock.img candidates work");std::string dir=argv[2],work=argv[3];
 BASE=work+"/cache/";IPC=work+"/ipc/";PARTITION=work+"/partition.img";
 for(auto d:{work,BASE,IPC,IPC+"requests",IPC+"responses"})require(mkdir(d.c_str(),0750)==0||errno==EEXIST,"mkdir "+d);
 auto stock=read(argv[1],IMAGE_SIZE);stock.resize(IMAGE_SIZE,0);put(PARTITION,stock);
 auto load=[&](const std::string& n){return read(dir+"/"+n+".img",IMAGE_SIZE);};
 has(call("info"),"Kalama v2");
 auto r=call("dump");has(r,"\"stock\":true");has(r,"\"backup\":true");require(read(IPC+"responses/vendor_boot.img",IMAGE_SIZE)==stock,"dump bytes");
 require(sha(read(BASE+"original.img",IMAGE_SIZE))==sha(stock),"backup bytes");std::cout<<"PASS info, dump and first stock backup\n";
 call("status");require(!exists(IPC+"responses/vendor_boot.img"),"dump removed on next request");
 put(IPC+"requests/candidate.img",load("edit"));r=call("apply");has(r,"\"mode\":\"in-place\"");has(r,"\"maxHz\":750000000");has(r,"\"applied\":true");
 require(!exists(IPC+"requests/candidate.img"),"candidate removed");std::cout<<"PASS apply edit (in-place)\n";
 put(IPC+"requests/candidate.img",load("add"));r=call("apply");has(r,"\"mode\":\"splice\"");has(r,"\"levels\":11");std::cout<<"PASS apply add from tuned image (splice)\n";
 put(IPC+"requests/candidate.img",load("foreign"));r=call("apply");has(r,"\"ignored\":\"/");std::cout<<"PASS foreign edit ignored and reported\n";
 put(IPC+"requests/candidate.img",load("dtb2"));r=call("apply",1);has(r,"Edit DTB 0");std::cout<<"PASS DTB 2 edit rejected\n";
 put(IPC+"requests/candidate.img",load("same"));r=call("apply");has(r,"\"mode\":\"restore\"");require(read(PARTITION,IMAGE_SIZE)==stock,"stock-table apply restores exact original");std::cout<<"PASS stock tables restore the exact signed original\n";
 put(IPC+"requests/candidate.img",load("grow"));call("apply");r=call("restore");has(r,"\"original\":true");require(read(PARTITION,IMAGE_SIZE)==stock,"restore");std::cout<<"PASS restore after splice\n";
 failWrites=1;put(IPC+"requests/candidate.img",load("edit"));r=call("apply",1);has(r,"Injected interrupted write");
 require(read(PARTITION,IMAGE_SIZE)==stock&&!exists(BASE+"writing"),"failed write rolls back to original");std::cout<<"PASS interrupted write rolled back to original\n";
 // Unknown non-stock image: refused, nothing written.
 put(IPC+"requests/candidate.img",load("edit"));call("apply");removefile(BASE+"applied.sha256");auto tuned=read(PARTITION,IMAGE_SIZE);
 put(IPC+"requests/candidate.img",load("add"));r=call("apply",1);has(r,"changed outside KonaBess");require(read(PARTITION,IMAGE_SIZE)==tuned,"refused write");
 r=call("restore");has(r,"\"original\":true");require(read(PARTITION,IMAGE_SIZE)==stock,"restore of same-firmware tuned image");std::cout<<"PASS unknown tuned image refused for apply, restorable on same firmware\n";
 // ROM update: new stock image (different ramdisk byte) becomes the backup.
 LEGACY=work+"/legacy";for(auto d:{LEGACY,LEGACY+"/pending",LEGACY+"/pending/abc"})require(mkdir(d.c_str(),0700)==0,"mkdir legacy");
 put(LEGACY+"/original.img",stock);put(LEGACY+"/pending/abc/x",bytes("x"));require(symlink(PARTITION.c_str(),(LEGACY+"/link").c_str())==0,"symlink");
 put(BASE+"rollback.zip.tmp",bytes("stale"));put(BASE+"lock",Bytes{});
 auto update=stock;update[5000]^=1;put(PARTITION,update);r=call("dump");has(r,"\"original\":true");require(read(BASE+"original.img",IMAGE_SIZE)==update,"backup refreshed");
 require(!exists(LEGACY)&&!exists(BASE+"rollback.zip.tmp")&&exists(BASE+"lock")&&exists(PARTITION),"flush removes old backups, keeps lock and symlink targets");
 std::cout<<"PASS firmware update flushes old backups and refreshes the stock backup\n";
 r=call("read /sys/class/kgsl/kgsl-3d0/devfreq/../../../../etc/passwd /sys/class/thermal/thermal_zone1x/temp");has(r,"\"values\":[null,null]");call("set governor",1);
 std::cout<<"PASS sysfs whitelist and malformed devfreq request\n";
 std::cout<<"ALL WORKER PASS\n";return 0;
}catch(const std::exception& e){std::cerr<<"FAIL: "<<e.what()<<"\n";return 1;}}
#else
int main(){if(getuid()!=0)return 1;try{
#ifdef KONABESS_RECOVERY
 recover();return 0;
#else
 return service();
#endif
}catch(const std::exception& e){fprintf(stderr,"UN1CA KonaBess: %s\n",e.what());return 1;}}
#endif
