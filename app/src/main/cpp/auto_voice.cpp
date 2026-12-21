#include "audio.hpp"
#include <rnnoise.h>

namespace studio {
namespace {
using Samples = std::array<float, block>;

// Keep a small overlap so an impulse across two RNNoise frames is repaired once.
constexpr int margin = 10;
void declick(float *x, int n, int left, int right) {
    for (int i=std::max(0,3-left); i<n && i+3<n+right; ++i) {
        float before=x[i-1], jump=x[i]-before;
        float slope=std::max(std::abs(before-x[i-2]),std::abs(x[i-2]-x[i-3]));
        if (std::abs(jump)<std::max(1500.f,7*slope)) continue;
        for (int width=1; width<=7 && i+width+2<n+right; ++width) {
            float after=x[i+width], drop=x[i+width-1]-after;
            if (drop*jump<=0 || std::abs(drop)<.6f*std::abs(jump)) continue;
            float tail=std::max(std::abs(x[i+width+1]-after),std::abs(x[i+width+2]-x[i+width+1]));
            if (std::abs(jump)<7*tail || std::abs(after-before)>.35f*std::abs(jump)) continue;
            for (int j=0;j<width;++j) x[i+j]=before+(after-before)*(j+1)/(width+1);
            i+=width-1;
            break;
        }
    }
}

template<class Consumer>
void scan(FILE *in,Frame offset,Frame length,Consumer consume) {
    if (fseeko(in,44+offset*2,SEEK_SET)) throw std::runtime_error("ev_ui_toma_incompleta");
    std::array<int16_t,block+margin> raw{};
    std::array<float,block+2*margin> window{};
    float *x=window.data()+margin;
    int buffered=0;
    for (Frame pos=0;pos<length;pos+=block) {
        int total=int(std::min<Frame>(block+margin,length-pos)), read=total-buffered;
        if (fread(raw.data(),2,read,in)!=size_t(read)) throw std::runtime_error("ev_ui_toma_incompleta");
        std::copy_n(raw.begin(),read,x+buffered);
        int n=std::min(block,total);
        declick(x,n,pos?margin:0,total-n);
        consume(x,n);
        buffered=total-n;
        if (buffered) std::copy_n(x+n-margin,margin+buffered,window.begin());
    }
}

float rms(const float *x,int n) {
    double energy=0;
    for (int i=0;i<n;++i) energy+=x[i]*x[i];
    return float(std::sqrt(energy/n));
}
}

// Two bounded-memory passes. The returned gain stays editable in the clip.
// A zero result leaves silence untouched, including in a batch of split takes.
int autoVoice(FILE *in,FILE *out,Frame offset,Frame length) {
    if (length<=0 || offset<0) throw std::runtime_error("ev_ui_selecciona_una_toma_2");
    std::array<int,97> levels{};
    double power=0,differences=0;
    float prior=0,peak=0,loudest=0;
    scan(in,offset,length,[&](const float *x,int n) {
        float level=rms(x,n);
        loudest=std::max(loudest,level);
        ++levels[std::clamp(int(20*std::log10(std::max(1.f,level))),0,96)];
        for (int i=0;i<n;++i) {
            peak=std::max(peak,std::abs(x[i]));
            power+=x[i]*x[i];
            differences+=(x[i]-prior)*(x[i]-prior);
            prior=x[i];
        }
    });
    if (loudest<32) return 0;
    // Lower 15th percentile estimates the room. Cap it for continuous singing.
    int rank=int(((length+block-1)/block)*.15),bin=0;
    while (bin<96 && rank>=levels[bin]) rank-=levels[bin++];
    float quiet=std::pow(10.f,bin/20.f);
    float floor=std::min(quiet,loudest*.12f);
    float wet=std::clamp(.20f+floor/loudest*1.5f,.20f,.38f);
    // A gentle presence shelf for dull recordings, less treble on bright ones.
    float shelf=std::clamp(.21f-float(std::sqrt(differences/power)), -.12f,.18f);
    float headroom=std::min(1.f,18000.f/peak);
    std::unique_ptr<DenoiseState,decltype(&rnnoise_destroy)> noise(rnnoise_create(nullptr),rnnoise_destroy);
    if (!noise) throw std::runtime_error("ev_ui_memoria_insuficiente");
    wav(out,length);
    Samples input{},dry{},denoised{};
    std::array<int16_t,block> ready{};
    float previous=0,high=0,low=0,gate=1,maxOutput=0;
    double activeEnergy=0;
    Frame activeFrames=0;
    int pending=0;
    auto process=[&](const float *x,int n) {
        input.fill(0);
        for (int i=0;i<n;++i) {
            high=.991f*(high+x[i]-previous); // 69 Hz high-pass at 48 kHz
            previous=x[i];
            low+=.31f*(high-low);
            input[i]=high+shelf*(high-low);
        }
        rnnoise_process_frame(noise.get(),denoised.data(),input.data());
        // Classic RNNoise is delayed by one 10 ms frame. Align the dry signal
        // and flush the last (possibly partial) frame before returning.
        if (pending) {
            float level=rms(dry.data(),pending);
            float target=.52f+.48f*std::clamp((level-floor)/(2*floor),0.f,1.f);
            double energy=0;
            for (int i=0;i<pending;++i) {
                gate+=(target-gate)*(target>gate?.012f:.00025f);
                ready[i]=pcm((dry[i]*(1-wet)+denoised[i]*wet)*gate*headroom);
                maxOutput=std::max(maxOutput,std::abs(float(ready[i])));
                energy+=double(ready[i])*ready[i];
            }
            if (level>std::max(2*floor,loudest*.063f)) {
                activeEnergy+=energy;
                activeFrames+=pending;
            }
            writeAll(out,ready.data(),pending*2);
        }
        dry=input;
        pending=n;
    };
    scan(in,offset,length,process);
    process(nullptr,0);
    if (fflush(out)) throw std::runtime_error("ev_ui_no_se_pudo_guardar_el_efecto");
    if (activeEnergy<=0) return 0;
    // Aim for -18 dBFS RMS during singing, -1 dBFS peak, at most +12 dB boost.
    // Avoid turning up a steady broadband noise bed in a split pause.
    bool steadyNoise=quiet>loudest*.55f && differences>power*.25;
    double boostLimit=steadyNoise?1.0:4.0;
    double gain=std::min({4125.0/std::sqrt(activeEnergy/activeFrames),29204.0/maxOutput,boostLimit/headroom});
    return std::max(1,int(gain*1000));
}
}

JNI_STUDIO(autoVoice)(JNIEnv *e,jobject,jstring from,jstring to,jlong offset,jlong length)->jint {
    try {
        auto in=studio::file(studio::str(e,from),"rb"),out=studio::file(studio::str(e,to),"wb");
        return studio::autoVoice(in.get(),out.get(),offset,length);
    } catch (const std::exception &err) { studio::fail(e,err); return 0; }
}
