// SPDX-License-Identifier: GPL-3.0-or-later
// Host test: candidate intake against the real stock vendor_boot.
#include "../native/rebuild.h"
#include <fstream>
#include <iostream>
using namespace gpu;
extern "C" void* avb_memcpy(void* a,const void* b,size_t n){return memcpy(a,b,n);}
extern "C" void* avb_memset(void* a,int v,size_t n){return memset(a,v,n);}
static Bytes load(const std::string& p){std::ifstream in(p,std::ios::binary);require(in.good(),"open "+p);return Bytes(std::istreambuf_iterator<char>(in),{});}
static void save(const std::string& p,const Bytes& b){std::ofstream o(p,std::ios::binary);o.write((const char*)b.data(),b.size());require(o.good(),"write "+p);}
static void expectFail(const Bytes& live,const std::string& path,const std::string& needle){
 try{plan(live,load(path));}catch(const std::exception& e){require(std::string(e.what()).find(needle)!=std::string::npos,"wrong error for "+path+": "+e.what());std::cout<<"PASS reject "<<path<<": "<<e.what()<<"\n";return;}
 throw std::runtime_error("accepted "+path);
}
int main(int argc,char** argv){try{
 require(argc==3,"usage: plan_test stock.img candidates-dir");
 auto live=load(argv[1]);live.resize(IMAGE_SIZE,0);std::string dir=argv[2];
 require(isStock(live),"stock image must decode as stock");
 auto t=table(live);require(sameBins(t.bins,inspect(live).bins),"fixed and generic decoders disagree on stock");
 std::cout<<"PASS stock decode "<<summary(inspect(live).bins)<<"\n";
 expectFail(live,dir+"/same.img","No GPU table changes");
 auto edit=plan(live,load(dir+"/edit.img"));require(edit.mode=="in-place"&&edit.bins[0].rows[0].frequency==750000000,"edit plan");
 require(table(edit.target).bins[0].rows[0].frequency==750000000,"edit readback");save(dir+"/edit.target.img",edit.target);
 std::cout<<"PASS edit -> "<<edit.mode<<" "<<summary(edit.bins)<<"\n";
 auto add=plan(live,load(dir+"/add.img"));require(add.mode=="splice"&&add.bins[0].rows.size()==11&&add.bins[0].rows[0].frequency==800000000,"add plan");
 save(dir+"/add.target.img",add.target);std::cout<<"PASS add -> "<<add.mode<<" "<<summary(add.bins)<<"\n";
 // A tuned (rebuilt) live image must still be inspectable and re-tunable.
 auto again=plan(add.target,load(dir+"/edit.img"));require(again.mode=="splice"&&again.bins[0].rows[0].frequency==750000000&&again.bins[0].rows.size()==10,"re-tune from rebuilt");
 require(!isStock(add.target)&&std::equal(again.target.begin()+4096,again.target.begin()+layout(live).dtb,live.begin()+4096),"re-tune keeps ramdisk");
 std::cout<<"PASS re-tune rebuilt image back to 10 levels\n";
 // Outside-bins edits are never written: the model string stays live.
 auto foreign=plan(live,load(dir+"/foreign.img"));require(foreign.ignored.find("/:model")!=std::string::npos||foreign.ignored.find("init-voltage")!=std::string::npos,"foreign reports ignored change");
 require(prop(inspect(foreign.target).base.root,"model")&&*prop(inspect(foreign.target).base.root,"model")==*prop(inspect(live).base.root,"model"),"foreign model must stay live");
 std::cout<<"PASS foreign edit ignored (first: "<<foreign.ignored<<")\n";
 // dtc corruption of qcom,init-voltage must never reach the target.
 {const std::string bob="/soc/apps_rsc@17a00000/drv@2/rpmh-regulator-bobb1/regulator-pm-humu-bob1";
  auto li=inspect(live),ti=inspect(add.target);auto lv=find(li.base.root,bob),tv=find(ti.base.root,bob);
  require(lv&&tv&&*prop(*lv,"qcom,init-voltage")==Bytes{0,0x32,0x4b,0}&&*prop(*tv,"qcom,init-voltage")==Bytes{0,0x32,0x4b,0},"bob1 init-voltage must stay 0x324b00");
  std::cout<<"PASS dtc-corrupted qcom,init-voltage not written (target keeps 00324b00)\n";}
 auto grow=plan(live,load(dir+"/grow.img"));require(grow.mode=="splice"&&grow.bins[0].rows.size()==15&&grow.bins[1].rows.size()==15,"grow plan");
 save(dir+"/grow.target.img",grow.target);
 std::cout<<"PASS grow -> "<<grow.mode<<" "<<summary(grow.bins)<<" (DTB section "<<layout(live).dtbSize<<" -> "<<layout(grow.target).dtbSize<<" bytes)\n";
 // Valid tables cannot outgrow the stock page slack; force a section shift with
 // FDT NOP tokens to exercise the moved AVB footer path.
 {auto li=inspect(live);Bytes base(live.begin()+li.d[0].offset,live.begin()+li.d[0].offset+li.d[0].size);
  size_t sb=be(base,8),ss=be(base,36),endTok=sb+ss-4;require(be(base,endTok)==9,"FDT end token");Bytes nops;for(int i=0;i<1100;i++)emit32(nops,4);
  base.insert(base.begin()+endTok,nops.begin(),nops.end());put(base,4,base.size());put(base,12,be(base,12)+nops.size());put(base,36,ss+nops.size());
  auto shifted=replaceBase(live,li,base);auto si=inspect(shifted);require(layout(shifted).table==layout(live).table+4096&&sameBins(si.bins,li.bins)&&differs(li.base,si.base).empty(),"forced shift");
  save(dir+"/shift.target.img",shifted);std::cout<<"PASS forced page shift: ramdisk table/bootconfig moved +4096, AVB footer relocated\n";}
 expectFail(live,dir+"/dtb2.img","Edit DTB 0");
 std::cout<<"ALL PASS\n";return 0;
}catch(const std::exception& e){std::cerr<<"FAIL: "<<e.what()<<"\n";return 1;}}
