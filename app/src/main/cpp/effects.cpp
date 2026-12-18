#include "audio.hpp"
#include "stretch/signalsmith-stretch.h"
#include <rnnoise.h>
extern "C" void *modern_create();
extern "C" void modern_free(void *);
extern "C" void modern_process(void *, float *, const float *);
namespace {
using namespace studio;
// Normalized cumulative difference (YIN) on a decimated analysis window.
double pitch(const std::array<float,2048> &samples){
    constexpr int span=256,maxLag=170;
    std::array<double,512> low{};for(int i=0;i<512;i++)for(int j=0;j<4;j++)low[i]+=samples[i*4+j]*.25;
    std::array<double,maxLag+1> diff{};double sum=0;
    for(int lag=1;lag<=maxLag;lag++){
        double d=0;for(int j=0;j<span;j++){double x=low[j]-low[j+lag];d+=x*x;}sum+=d;diff[lag]=sum>1?d*lag/sum:1;
    }
    for(int lag=11;lag<maxLag;lag++){
        if(diff[lag]>.13)continue;
        while(lag+1<maxLag&&diff[lag+1]<diff[lag])++lag;
        double curvature=diff[lag-1]+diff[lag+1]-2*diff[lag];
        double offset=curvature>1e-10?.5*(diff[lag-1]-diff[lag+1])/curvature:0;
        return 12000.0/(lag+std::clamp(offset,-.5,.5));
    }
    return 0;
}
double target(double midi,int root,bool minor,int steps,const std::vector<int64_t>& chords,Frame at){
    const int majorNotes[]={0,2,4,5,7,9,11},minorNotes[]={0,2,3,5,7,8,10};
    const int *scale=minor?minorNotes:majorNotes;
    auto degree=[&](int k){int octave=int(std::floor(k/7.0));return root+12*octave+scale[k-octave*7];};
    int nearest=0;double best=1000;
    for(int i=-14;i<90;i++){double dist=std::abs(degree(i)-midi);if(dist<best){best=dist;nearest=i;}}
    int result=degree(nearest+steps);
    if(steps)for(size_t i=0;i+2<chords.size();i+=3){
        if(at<chords[i]||at>=chords[i+1])continue;
        int mask=chords[i+2];int candidate=result;double distance=1000;
        for(int k=-3;k<=3;k++){int n=degree(nearest+steps+k);if((steps>0?n<=midi:n>=midi)||!(mask&(1<<((n%12+12)%12))))continue;
            if(std::abs(n-result)<distance){distance=std::abs(n-result);candidate=n;}}
        return candidate;
    }
    return result;
}
}
using namespace studio;
JNI_STUDIO(effect)(JNIEnv *e,jobject,jstring from,jstring to,jlong offset,jlong length,jint mode,jint root,jboolean minor,jint steps,jfloat strength,jlong clipAt,jlongArray chordData)->void{
    try{
        if(length<=0)throw std::runtime_error("ev_ui_selecciona_una_toma_2");
        auto in=file(str(e,from),"rb"),out=file(str(e,to),"wb");fseeko(in.get(),44+offset*2,SEEK_SET);wav(out.get(),length);
        std::unique_ptr<DenoiseState,decltype(&rnnoise_destroy)> noise(nullptr,rnnoise_destroy);
        signalsmith::stretch::SignalsmithStretch<float> shift(3);int delay;
        std::unique_ptr<void,decltype(&modern_free)> modern(nullptr,modern_free);
        if(mode==2){modern.reset(modern_create());if(!modern)throw std::runtime_error("ev_ui_memoria_insuficiente");delay=block*2;}
        else if(mode==0){noise.reset(rnnoise_create(nullptr));if(!noise)throw std::runtime_error("ev_ui_memoria_insuficiente");delay=block;}
        else {shift.presetDefault(1,rate);shift.setFormantFactor(1.f,true);delay=shift.inputLatency()+shift.outputLatency();}
        auto chords=longs(e,chordData);std::array<float,2048> history{};
        std::array<float,block> input{},output{},dryPrev{},dryPrev2{};std::array<int16_t,block> raw{},ready{};
        double smooth=0;Frame sent=0;float *pin=input.data(),*pout=output.data();
        while(sent<length+delay){
            int count=int(std::clamp<Frame>(length-sent,0,block));raw.fill(0);
            if(count&&fread(raw.data(),2,count,in.get())!=size_t(count))throw std::runtime_error("ev_ui_toma_incompleta");
            for(int j=0;j<block;j++)input[j]=raw[j];
            if(mode==2){
                modern_process(modern.get(),output.data(),input.data());
                for(int j=0;j<block;j++)output[j]=dryPrev2[j]*(1-strength)+output[j]*strength;
                dryPrev2=dryPrev;dryPrev=input;
            }else if(mode==0){
                rnnoise_process_frame(noise.get(),output.data(),input.data());
                for(int j=0;j<block;j++)output[j]=dryPrev[j]*(1-strength)+output[j]*strength;
                dryPrev=input;
            }else{
                std::move(history.begin()+block,history.end(),history.begin());std::copy(input.begin(),input.end(),history.end()-block);
                double hz=pitch(history);
                double wanted=0;
                if(hz>0){double midi=69+12*std::log2(hz/440);wanted=target(midi,root,minor,steps,chords,clipAt+std::max<Frame>(0,sent-1024))-midi;
                    wanted=steps?wanted:std::clamp(wanted,-.75,.75)*strength;}
                smooth+=(wanted-smooth)*(steps?.65:.25);
                if(hz>0)shift.setFormantBase(hz/rate);
                shift.setTransposeSemitones(smooth);
                shift.process(&pin,block,&pout,block);
            }
            int a=int(std::clamp<Frame>(delay-sent,0,block));int b=int(std::clamp<Frame>(length+delay-sent,0,block));
            for(int j=a;j<b;j++)ready[j]=pcm(output[j]);if(b>a)writeAll(out.get(),ready.data()+a,(b-a)*2);sent+=block;
        }
        if(fflush(out.get()))throw std::runtime_error("ev_ui_no_se_pudo_guardar_el_efecto");
    }catch(const std::exception &err){fail(e,err);}
}
