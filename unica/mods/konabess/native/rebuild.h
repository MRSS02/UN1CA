// SPDX-License-Identifier: GPL-3.0-or-later
// KonaBess Next candidate intake for dm3q vendor_boot.
//
// The app rebuilds DTBs with dtc, so a candidate image is never trusted as a
// whole. Only the GPU bins of DTB 0 (Kalama v2, the booted device tree) are
// taken from it. Everything else is copied from the live partition:
//  - bins fit the original subtree  -> audited in-place editBins()
//  - bins grew (added levels)       -> the live DTB 0 with only its bins
//    subtree re-serialized (strings/header shifted); no candidate bytes.
#pragma once
#include "image.h"
#include <set>
namespace gpu {

inline const std::string BIN_PATH="/soc/qcom,kgsl-3d0@3d00000/qcom,gpu-pwrlevel-bins";

struct Layout {size_t dtb=0,dtbSize=0,table=0,tableSize=0,bootconfig=0,bootconfigSize=0,end=0;};
// vendor_boot_img_hdr_v4: dtb_size@2100, vendor_ramdisk_table_size@2112, bootconfig_size@2124.
inline Layout layout(const Bytes& b){
 range(b,0,4096);
 require(std::memcmp(b.data(),"VNDRBOOT",8)==0&&le(b,8)==4&&le(b,12)==4096&&le(b,2096)==2128,"Unsupported vendor_boot header");
 Layout l;l.dtb=4096+align(le(b,24),4096);l.dtbSize=le(b,2100);l.table=l.dtb+align(l.dtbSize,4096);l.tableSize=le(b,2112);
 l.bootconfig=l.table+align(l.tableSize,4096);l.bootconfigSize=le(b,2124);l.end=l.bootconfig+align(l.bootconfigSize,4096);
 require(l.dtbSize>0&&l.dtbSize<=16*1024*1024&&l.tableSize<=1024*1024&&l.bootconfigSize<=1024*1024,"Invalid vendor_boot section sizes");
 range(b,l.dtb,l.dtbSize);range(b,l.table,l.tableSize);range(b,l.bootconfig,l.bootconfigSize);return l;
}
struct Span {size_t offset=0,size=0;};
inline std::vector<Span> dtbs(const Bytes& b,const Layout& l){
 std::vector<Span> out;size_t p=l.dtb,end=l.dtb+l.dtbSize;
 while(p<end){require(out.size()<16&&end-p>=40&&be(b,p)==0xd00dfeed,"Invalid DTB in vendor_boot");size_t n=be(b,p+4);require(n>=40&&n<=end-p,"Truncated DTB in vendor_boot");out.push_back({p,n});p+=n;}
 require(!out.empty(),"vendor_boot has no DTB");return out;
}

// Generic, bounded FDT tree. Property order is kept; comparison is by name.
struct Tree {std::string name;std::vector<std::pair<std::string,Bytes>> props;std::vector<Tree> kids;size_t begin=0,end=0;};
struct Fdt {Tree root;Bytes reserve;uint32_t cpu=0;size_t base=0,strings=0,stringsEnd=0;};
inline Fdt parseFdt(const Bytes& b,const Span& s){
 size_t d=s.offset,total=s.size;require(be(b,d)==0xd00dfeed&&be(b,d+20)==17&&be(b,d+24)<=17,"Invalid DTB header or version");
 size_t sb=be(b,d+8),strings=be(b,d+12),rsv=be(b,d+16),ns=be(b,d+32),ss=be(b,d+36);
 require(sb>=40&&sb%4==0&&ss%4==0&&sb<=total&&ss<=total-sb&&strings<=total&&ns<=total-strings&&rsv>=40&&rsv%8==0&&rsv<total,"Bad DTB sections");
 Fdt f;f.base=d;f.strings=d+strings;f.stringsEnd=d+strings+ns;f.cpu=be(b,d+28);
 for(size_t p=d+rsv;;p+=16){require(p+16<=d+total,"Unterminated memory reservation map");bool zero=be64(b,p)==0&&be64(b,p+8)==0;f.reserve.insert(f.reserve.end(),b.begin()+p,b.begin()+p+16);if(zero)break;require(f.reserve.size()<16*64,"Too many memory reservations");}
 std::vector<Tree*> stack;std::vector<std::set<std::string>> seen;size_t p=d+sb,end=d+sb+ss;unsigned tokens=0;bool done=false;
 while(p<end){require(++tokens<400000,"Excessive FDT tokens");size_t start=p;uint32_t t=be(b,p);p+=4;
  if(t==1){require(stack.size()<32,"Excessive FDT depth");auto name=strz(b,p,end);require(name.size()<=128,"Oversized FDT node name");p=d+align(p-d+name.size()+1,4);require(p<=end,"Truncated FDT node");
   Tree* node;if(stack.empty()){require(f.root.begin==0&&!done,"Multiple FDT roots");node=&f.root;}else{require(stack.back()->kids.size()<4096,"Too many FDT nodes");stack.back()->kids.emplace_back();node=&stack.back()->kids.back();}
   node->name=name;node->begin=start-d;stack.push_back(node);seen.emplace_back();}
  else if(t==2){require(!stack.empty(),"Unbalanced FDT node");stack.back()->end=p-d;stack.pop_back();seen.pop_back();if(stack.empty())done=true;}
  else if(t==3){require(!stack.empty()&&p+8<=end,"Invalid FDT property");uint32_t n=be(b,p),off=be(b,p+4);p+=8;require(off<ns&&n<=end-p,"FDT property outside sections");
   auto name=strz(b,f.strings+off,f.stringsEnd);require(seen.back().insert(name).second,"Duplicate FDT property: "+name);
   require(stack.back()->props.size()<65536,"Too many FDT properties");stack.back()->props.emplace_back(name,Bytes(b.begin()+p,b.begin()+p+n));p=d+align(p-d+n,4);require(p<=end,"Truncated FDT property");}
  else if(t==4)continue;
  else if(t==9){require(stack.empty()&&done,"Unclosed FDT node");return f;}
  else throw std::runtime_error("Invalid FDT token");
 }
 throw std::runtime_error("Missing FDT end token");
}
inline const Tree* find(const Tree& root,const std::string& path){
 const Tree* n=&root;size_t p=1;
 while(p<path.size()){size_t q=path.find('/',p);auto part=path.substr(p,q==std::string::npos?std::string::npos:q-p);const Tree* next=nullptr;
  for(auto& k:n->kids)if(k.name==part){require(!next,"Duplicate FDT node: "+part);next=&k;}
  if(!next){return nullptr;}
  n=next;if(q==std::string::npos)break;
  p=q+1;}
 return n;
}
inline const Bytes* prop(const Tree& n,const std::string& name){for(auto& p:n.props)if(p.first==name)return &p.second;return nullptr;}
// Everything except the GPU bins subtree must match exactly. Returns the first
// differing path, or an empty string.
inline std::string differs(const Tree& a,const Tree& b,const std::string& path,bool skipBins=true){
 if(skipBins&&path==BIN_PATH)return "";
 if(a.name!=b.name)return path+" (node name)";
 if(a.props.size()!=b.props.size())return path+" (property count)";
 for(auto& p:a.props){auto q=prop(b,p.first);if(!q||*q!=p.second)return path+":"+p.first;}
 if(a.kids.size()!=b.kids.size())return path+" (child count)";
 for(size_t i=0;i<a.kids.size();i++){auto child=(path=="/"?"":path)+"/"+a.kids[i].name;auto r=differs(a.kids[i],b.kids[i],child,skipBins);if(!r.empty())return r;}
 return "";
}
inline std::string differs(const Fdt& a,const Fdt& b,bool skipBins=true){
 if(a.reserve!=b.reserve)return "memory reservation map";
 if(a.cpu!=b.cpu)return "boot CPU id";
 return differs(a.root,b.root,"/",skipBins);
}
// Kalama v2 + Gen7-2-1 + ten-level DDR table: the same capability gate as locateBins().
inline void capabilities(const Fdt& f){
 auto c=prop(f.root,"compatible"),m=prop(f.root,"qcom,msm-id");
 require(c&&*c==Bytes{'q','c','o','m',',','k','a','l','a','m','a',0}&&m&&*m==Bytes{0,0,2,7,0,2,0,0},"DTB 0 is not Kalama v2");
 auto gpu=find(f.root,"/soc/qcom,kgsl-3d0@3d00000");require(gpu!=nullptr,"Missing GPU node");
 auto gc=prop(*gpu,"compatible");const std::string text="qcom,adreno-gpu-gen7-2-1";Bytes needle(text.begin(),text.end());needle.push_back(0);
 require(gc&&std::search(gc->begin(),gc->end(),needle.begin(),needle.end())!=gc->end(),"GPU is not Adreno Gen7-2-1");
 auto bus=prop(*gpu,"qcom,bus-table-ddr");require(bus&&bus->size()==40,"Changed GPU DDR table capacity; audit bus limits");
 for(auto& p:gpu->props)if(p.first.find("qcom,bus-table-ddr")==0)require(p.second.size()==40,"Changed GPU DDR table capacity; audit bus limits");
 require(find(f.root,BIN_PATH)!=nullptr,"Missing GPU bins");
}
// Decode and validate the bins of a parsed DTB with the audited rules.
inline GpuBins binsOf(const Bytes& b,const Fdt& f){
 auto node=find(f.root,BIN_PATH);require(node&&node->end>node->begin,"Missing GPU bins");
 Bytes zone(b.begin()+f.base+node->begin,b.begin()+f.base+node->end);size_t p=0;
 // parseNode() resolves property names against this DTB's own string table.
 auto tree=parseNode(zone,p,b,f.strings,f.stringsEnd);require(p==zone.size(),"Unexpected data in GPU bins");
 return decodeBins(tree,referenceBins(b,f.strings,f.stringsEnd));
}
inline bool sameBins(const GpuBins& a,const GpuBins& b){
 for(int i=0;i<2;i++){if(a[i].initial!=b[i].initial||a[i].minimum!=b[i].minimum||a[i].rows.size()!=b[i].rows.size())return false;
  for(size_t r=0;r<a[i].rows.size();r++){auto& x=a[i].rows[r];auto& y=b[i].rows[r];
   if(x.frequency!=y.frequency||x.voltage!=y.voltage||x.bus!=y.bus||x.minimum!=y.minimum||x.maximum!=y.maximum||x.hasAcd!=y.hasAcd||x.acd!=y.acd)return false;}}
 return true;
}
struct Image {Layout l;std::vector<Span> d;Fdt base;GpuBins bins;};
// Any supported image: stock layout, in-place edit, or a rebuilt DTB 0.
inline Image inspect(const Bytes& b){
 Image i;i.l=layout(b);i.d=dtbs(b,i.l);require(i.d.size()==4,"Expected four Kalama DTBs in vendor_boot");
 i.base=parseFdt(b,i.d[0]);capabilities(i.base);i.bins=binsOf(b,i.base);return i;
}
inline GpuBins stockBins(){auto names=referenceStrings();size_t p=0;auto ref=parseNode(STOCK_BINS,p,names,0,names.size());return decodeBins(ref,ref);}
inline bool isStock(const Bytes& b){return sameBins(inspect(b).bins,stockBins());}
inline std::string summary(const GpuBins& bins){
 std::string r="[";for(int i=0;i<2;i++){if(i)r+=',';r+="{\"levels\":"+std::to_string(bins[i].rows.size())+",\"maxHz\":"+std::to_string(bins[i].rows.empty()?0:bins[i].rows[0].frequency)+"}";}return r+"]";
}

// Same unsigned hash footer as footer(), for an image whose data moved by delta
// bytes (multiple of 4096). Parameters are read from the live, Samsung-signed image.
inline void footerShift(Bytes& out,const Bytes& live,size_t delta){
 require(out.size()==IMAGE_SIZE&&live.size()==IMAGE_SIZE&&delta%4096==0,"Bad footer request");
 size_t fo=live.size()-64;require(std::memcmp(live.data()+fo,"AVBf",4)==0,"Missing AVB footer");
 uint64_t original=be64(live,fo+12),vo=be64(live,fo+20),vs=be64(live,fo+28);
 require(original>4096&&original<=vo&&vo%4096==0&&vo<live.size()-4096&&vs>=256&&vs<=4096,"Unsupported AVB layout");
 range(live,vo,vs);require(std::memcmp(live.data()+vo,"AVB0",4)==0,"Missing embedded vbmeta");
 size_t aux=vo+256+be64(live,vo+12),desc=aux+be64(live,vo+96),dlen=be64(live,vo+104);
 range(live,desc,dlen);require(dlen>=132&&be64(live,desc)==2,"Unsupported AVB descriptor");
 require(be64(live,desc+16)==original&&strz(live,desc+24,desc+56)=="sha256"&&be(live,desc+56)==11&&be(live,desc+60)==32&&be(live,desc+64)==32,"Unsupported vendor_boot hash descriptor");
 range(live,desc,207);require(std::memcmp(live.data()+desc+132,"vendor_boot",11)==0,"Wrong AVB partition");
 uint64_t newOriginal=original+delta,newVo=vo+delta;require(newVo+4096<=out.size()-64,"Rebuilt vendor_boot leaves no room for AVB metadata");
 Bytes salt(live.begin()+desc+143,live.begin()+desc+175),data=salt;data.insert(data.end(),out.begin(),out.begin()+newOriginal);Bytes d=digest(data);
 Bytes vb(512,0);std::memcpy(vb.data(),"AVB0",4);put(vb,4,1);put64(vb,20,256);put64(vb,104,208);put64(vb,112,be64(live,vo+112));
 std::memcpy(vb.data()+128,"UN1CA KonaBess",14);size_t q=256;put64(vb,q,2);put64(vb,q+8,192);put64(vb,q+16,newOriginal);
 std::memcpy(vb.data()+q+24,"sha256",6);put(vb,q+56,11);put(vb,q+60,32);put(vb,q+64,32);put(vb,q+68,be(live,desc+68));
 std::memcpy(vb.data()+q+132,"vendor_boot",11);std::copy(salt.begin(),salt.end(),vb.begin()+q+143);std::copy(d.begin(),d.end(),vb.begin()+q+175);
 std::fill(out.begin()+newOriginal,out.end(),0);std::copy(vb.begin(),vb.end(),out.begin()+newVo);
 std::copy(live.begin()+fo,live.end(),out.begin()+fo);put64(out,fo+12,newOriginal);put64(out,fo+20,newVo);put64(out,fo+28,vb.size());
}
// Live layout with DTB 0 swapped. Ramdisk, DTBs 1-3, ramdisk table and
// bootconfig are copied byte-for-byte from the live image.
inline Bytes replaceBase(const Bytes& live,const Image& li,const Bytes& base){
 const auto& l=li.l;Bytes section(base);for(size_t i=1;i<li.d.size();i++)section.insert(section.end(),live.begin()+li.d[i].offset,live.begin()+li.d[i].offset+li.d[i].size);
 Bytes out(IMAGE_SIZE,0);std::copy(live.begin(),live.begin()+l.dtb,out.begin());for(int i=0;i<4;i++)out[2100+i]=(section.size()>>(8*i))&255;
 size_t table=l.dtb+align(section.size(),4096),boot=table+align(l.tableSize,4096),end=boot+align(l.bootconfigSize,4096);
 require(end+4096<=IMAGE_SIZE,"Rebuilt vendor_boot exceeds the partition");
 std::copy(section.begin(),section.end(),out.begin()+l.dtb);
 std::copy(live.begin()+l.table,live.begin()+l.table+l.tableSize,out.begin()+table);
 std::copy(live.begin()+l.bootconfig,live.begin()+l.bootconfig+l.bootconfigSize,out.begin()+boot);
 require(end>=l.end,"Rebuilt vendor_boot shrank below the live layout");footerShift(out,live,end-l.end);return out;
}

// Live DTB 0 with only the GPU bins subtree replaced by a fresh serialization.
// Requires the usual header|rsvmap|struct|strings order with strings last.
inline Bytes spliceBins(const Bytes& live,const Image& li,const GpuBins& bins){
 const auto& s=li.d[0];size_t d=s.offset;Bytes dtb(live.begin()+d,live.begin()+d+s.size);
 size_t sb=be(dtb,8),strings=be(dtb,12),ss=be(dtb,36),ns=be(dtb,32);
 require(strings==sb+ss&&strings+ns==dtb.size(),"Unsupported DTB section order for GPU table growth");
 auto node=find(li.base.root,BIN_PATH);require(node!=nullptr,"Missing GPU bins");
 Bytes zone;serialize(encodeBins(bins,referenceBins(live,li.base.strings,li.base.stringsEnd)),zone);
 Bytes out(dtb.begin(),dtb.begin()+node->begin);out.insert(out.end(),zone.begin(),zone.end());out.insert(out.end(),dtb.begin()+node->end,dtb.end());
 int64_t delta=int64_t(zone.size())-int64_t(node->end-node->begin);require(delta%4==0,"Unaligned GPU subtree");
 put(out,4,uint32_t(int64_t(dtb.size())+delta));put(out,12,uint32_t(int64_t(strings)+delta));put(out,36,uint32_t(int64_t(ss)+delta));
 return out;
}

// DTBs 1-3 are never written. Changed GPU tables there mean the user edited
// a device tree this phone (Kalama v2) does not boot. Returns the candidate DTBs.
inline std::vector<Span> otherDtbs(const Bytes& live,const Image& li,const Bytes& candidate){
 auto cd=dtbs(candidate,layout(candidate));require(cd.size()==li.d.size(),"Candidate changed the number of DTBs");
 for(size_t i=1;i<cd.size();i++){auto a=parseFdt(live,li.d[i]),b=parseFdt(candidate,cd[i]);auto x=find(a.root,BIN_PATH),y=find(b.root,BIN_PATH);
  require((x==nullptr)==(y==nullptr)&&(!x||differs(*x,*y,BIN_PATH,false).empty()),"Edit DTB 0 (Kalama v2, the running device tree). DTB "+std::to_string(i)+" GPU tables were changed");}
 return cd;
}
struct Plan {Bytes target;std::string mode,ignored;GpuBins bins;};
// Only numbers leave the candidate: its decoded, validated DTB 0 GPU bins.
// Candidate bytes are never written. dtc round trips are lossy on this DTB
// (e.g. qcom,init-voltage <0x324b00> decompiles to "\02K" and recompiles as
// 02 4b 00), so differences outside the bins are reported, not applied.
inline Plan plan(const Bytes& live,const Bytes& candidate){
 require(live.size()==IMAGE_SIZE,"Unsupported vendor_boot partition size");require(candidate.size()<=IMAGE_SIZE,"Candidate image is larger than vendor_boot");
 auto li=inspect(live);auto cd=otherDtbs(live,li,candidate);
 auto cf=parseFdt(candidate,cd[0]);Plan r;r.ignored=differs(li.base,cf);r.bins=binsOf(candidate,cf);
 require(!sameBins(r.bins,li.bins),"No GPU table changes found in DTB 0");
 // Prefer the audited fixed-capacity edit while the live DTB 0 keeps its stock layout.
 bool fits=false;try{auto t=table(live);Bytes z;serialize(encodeBins(r.bins,t.reference),z);fits=z.size()<=BINS_SIZE;}catch(const std::exception&){fits=false;}
 if(fits){r.mode="in-place";r.target=editBins(live,r.bins);}
 else{r.mode="splice";r.target=replaceBase(live,li,spliceBins(live,li,r.bins));}
 // Independent readback of the planned image against the live partition.
 auto ti=inspect(r.target);require(sameBins(ti.bins,r.bins),"GPU table readback validation failed");
 require(differs(li.base,ti.base).empty(),"Planned image changed DTB 0 outside the GPU tables");
 for(size_t i=1;i<ti.d.size();i++)require(Bytes(live.begin()+li.d[i].offset,live.begin()+li.d[i].offset+li.d[i].size)==Bytes(r.target.begin()+ti.d[i].offset,r.target.begin()+ti.d[i].offset+ti.d[i].size),"Planned image changed another DTB");
 require(std::equal(live.begin()+4096,live.begin()+li.l.dtb,r.target.begin()+4096),"Planned image changed the vendor ramdisk");
 require(std::equal(live.begin()+li.l.table,live.begin()+li.l.table+li.l.tableSize,r.target.begin()+ti.l.table)&&std::equal(live.begin()+li.l.bootconfig,live.begin()+li.l.bootconfig+li.l.bootconfigSize,r.target.begin()+ti.l.bootconfig),"Planned image changed ramdisk table or bootconfig");
 return r;
}
} // namespace gpu
