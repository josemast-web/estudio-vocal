#pragma once
#include "mixer.hpp"
#include "signalsmith-linear/fft.h"

namespace studio {
// Playback and offline analysis use the same limiter, clock, loop boundaries and level.
// Do not scale the microphone, saved mix, exported audio or calibration pulses.
inline int renderGuide(Mix &mix,Frame pos,Frame a,Frame b,int percent,int16_t *dst){
    int n=block;
    if(b>a){
        if(pos>=b)pos=a+(pos-a)%(b-a);
        n=int(std::min<Frame>(block,b-pos));
    }
    mix.render(pos,n,dst);
    if(percent!=100)for(int i=0;i<2*n;i++)dst[i]=int16_t(int(dst[i])*percent/100);
    return n;
}

// Runs after the original take is safely committed. Reconstruct the reference in
// bounded memory rather than writing a second file during live recording.
class GuideReader {
    Mix &mix;
    Frame start,loopA,loopB,emitted=0;
    int percent,remaining=0,index=0;
    std::array<int16_t,block*2> stereo{};
public:
    GuideReader(Mix &m,Frame at,Frame lead,Frame count,Frame a,Frame b,int level):
        mix(m),start(at-lead),loopA(a),loopB(b),percent(level){
        mix.reset();mix.punch=at;mix.countFrames=count;
    }
    float next(Frame frame){
        if(frame<0)return 0;
        while(emitted<=frame){
            if(!remaining){remaining=renderGuide(mix,start+emitted,loopA,loopB,percent,stereo.data());index=0;}
            int n=int(std::min<Frame>(remaining,frame-emitted+1));
            emitted+=n;index+=2*n;remaining-=n;
        }
        return .5f*(stereo[index-2]+stereo[index-1]);
    }
};

class EchoCheck {
    using C=std::complex<float>;
    using Spectrum=std::vector<C>;
    static constexpr int N=16384,hop=N/2;
    signalsmith::linear::SimpleFFT<float> fft{N};
    Spectrum tmp=Spectrum(N),x=Spectrum(N),y=Spectrum(N),h=Spectrum(N);
    std::vector<float> window=std::vector<float>(N);
    struct Stats {
        Spectrum cross=Spectrum(N);
        std::vector<float> power=std::vector<float>(N),mic=std::vector<float>(N);
        int windows=0;
    };
    // Regularised, phase-weighted cross correlation. A steady sung note alone
    // has too few independent frequency bins to identify an acoustic path.
    int delay(const Stats &s){
        if(!s.windows)return N;
        float floorX=*std::max_element(s.power.begin(),s.power.end())*.0001f;
        float floorY=*std::max_element(s.mic.begin(),s.mic.end())*.0001f;
        double power=0;
        for(int k=0;k<N;k++){
            int bin=std::min(k,N-k);
            tmp[k]=(bin>=45&&bin<4100)?s.cross[k]/std::sqrt((s.power[k]+floorX+1)*(s.mic[k]+floorY+1)):C{};
            power+=std::norm(tmp[k]);
        }
        fft.ifft(tmp.data(),y.data());
        float best=0;int lag=0;
        for(int d=-N/4;d<=N/4;d++){
            float v=std::abs(y[(d+N)%N].real());
            if(v>best){best=v;lag=d;}
        }
        if(best<65||best<7*std::sqrt(power))return N;
        return lag;
    }
public:
    static constexpr int span=12*N,pad=N/2;
    EchoCheck(){for(int i=0;i<N;i++)window[i]=std::sin(float(tau*.5*i/N));}
    // An impulse response must be repeatable in separate groups of windows.
    // Keep just the direct path and early reflections, not arbitrary vocal correlations.
    bool estimate(const float *ref,const int16_t *mic,int n){
        Stats s[2];int usable=0;
        for(int i=0;i+N<=n;i+=hop){
            double xx=0,yy=0;
            for(int j=0;j<N;j++){
                tmp[j]=ref[i+j]*window[j];xx+=std::norm(tmp[j]);yy+=float(mic[i+j])*mic[i+j];
            }
            if(xx<N*16.0||yy<N*36.0)continue;
            fft.fft(tmp.data(),x.data());
            for(int j=0;j<N;j++)tmp[j]=mic[i+j]*window[j];
            fft.fft(tmp.data(),y.data());
            // Keep neighbouring overlapping windows in the same group.
            auto &acc=s[(i/(2*hop))%2];acc.windows++;usable++;
            for(int k=0;k<N;k++){
                acc.cross[k]+=std::conj(x[k])*y[k];
                acc.power[k]+=std::norm(x[k]);acc.mic[k]+=std::norm(y[k]);
            }
        }
        if(usable<3)return false;
        int a=delay(s[0]),b=delay(s[1]);
        if(a==N||b==N||std::abs(a-b)>72)return false;
        float strongest=0;
        for(int k=0;k<N;k++)strongest=std::max(strongest,s[0].power[k]+s[1].power[k]);
        for(int k=0;k<N;k++){
            tmp[k]=(s[0].cross[k]+s[1].cross[k])/(s[0].power[k]+s[1].power[k]+strongest*.00008f+1);
        }
        fft.ifft(tmp.data(),y.data());
        std::fill(tmp.begin(),tmp.end(),C{});
        for(int j=-120;j<=480;j++){
            int k=(N+a+j)%N;
            float w=std::min({1.f,(j+120)/48.f,(480-j)/140.f});
            tmp[k]=y[k].real()*w/N;
        }
        fft.fft(tmp.data(),h.data());
        return true;
    }
    // Overlap-save convolution. Verify that subtracting the prediction actually
    // reduces energy in the microphone signal, including when the singer enters.
    bool subtract(const float *ref,int16_t *mic,int n){
        std::vector<float> echo(n);
        double dot=0,square=0,total=0;
        for(int i=0;i<n;i+=hop/2){
            for(int j=0;j<N;j++)tmp[j]=ref[i+j-3*N/8];
            fft.fft(tmp.data(),x.data());
            for(int k=0;k<N;k++)tmp[k]=x[k]*h[k];
            fft.ifft(tmp.data(),y.data());
            for(int j=0;j<hop/2&&i+j<n;j++){
                float v=y[j+3*N/8].real()/N;
                echo[i+j]=v;dot+=v*mic[i+j];square+=v*v;total+=float(mic[i+j])*mic[i+j];
            }
        }
        if(square<4*n||dot<.18*std::sqrt(square*total))return false;
        float gain=float(.85*std::min(1.2,dot/square));
        for(int i=0;i<n;i++){
            float fade=std::min({1.f,i/480.f,(n-1-i)/480.f});
            float next=mic[i]-gain*fade*echo[i];
            if(std::isfinite(next))mic[i]=pcm(next);
        }
        return true;
    }
};

// 0 = insufficient evidence, 1 = return detected, 2 = reduced copy written.
inline int inspectGuide(Mix &mix,const std::string &path,const std::string &dest,Frame frames,
                        Frame at,Frame lead,Frame count,Frame a,Frame b,int percent,Frame correction){
    if(frames<rate/2||path==dest)return 0;
    auto input=file(path,"rb");
    if(fseeko(input.get(),44,SEEK_SET))throw std::runtime_error("ev_ui_audio_incompleto");
    File output(nullptr,fclose);
    if(!dest.empty()){output=file(dest,"wb");wav(output.get(),frames);}
    GuideReader guide(mix,at,lead,count,a,b,percent);
    EchoCheck check;
    constexpr int span=EchoCheck::span,pad=EchoCheck::pad;
    std::vector<int16_t> mic(span);
    std::vector<float> ref(span+3*pad);
    Frame next=0;
    int result=0;
    for(Frame pos=0;pos<frames;pos+=span){
        int n=int(std::min<Frame>(frames-pos,span));
        if(fread(mic.data(),2,n,input.get())!=size_t(n))throw std::runtime_error("ev_ui_audio_incompleto");
        if(pos)std::copy_n(ref.begin()+span,3*pad,ref.begin());
        for(;next<pos+n+2*pad;next++)ref[pad+next-pos]=guide.next(lead+correction+next);
        if(check.estimate(ref.data()+pad,mic.data(),n)){
            if(!output)return 1;
            result=std::max(result,1);
            if(check.subtract(ref.data()+pad,mic.data(),n))result=2;
        }
        if(output)writeAll(output.get(),mic.data(),n*2);
    }
    if(output&&fflush(output.get()))throw std::runtime_error("ev_ui_error_al_guardar_2");
    return result;
}
}
