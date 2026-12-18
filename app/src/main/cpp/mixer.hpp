#pragma once
#include "audio.hpp"
#include <map>
namespace studio {
constexpr double tau=6.283185307179586;
struct Clip { File source; Frame at,offset,length,fadeIn,fadeOut; float gain; int track; };
struct Note {Frame at,length; int midi;};
using StereoBlock=std::array<float,block*2>;
struct Bus {
    float left=.70710678f,right=.70710678f,send=0,previous=0,high=0,env=0;
    int preset=0;
    void reset(){previous=high=env=0;}
    float process(float x){
        if(!preset)return x;
        const float alpha=preset==3?.982f:preset==2?.986f:.990f;
        high=alpha*(high+x-previous); previous=x;
        float a=std::abs(high)/32768.f;
        env+=(a-env)*(a>env?.007f:.00022f);
        const float threshold=preset==3?.17f:preset==2?.23f:.33f;
        return high*(env>threshold?std::pow(threshold/env,preset==1?.45f:.66f):1.f);
    }
};
struct Room {
    std::array<std::vector<float>,4> delay;
    std::array<size_t,4> positions{};
    Room(){int lengths[]={1499,1867,2111,2381};for(int i=0;i<4;i++)delay[i].resize(lengths[i]);}
    void reset(){for(auto &d:delay)std::fill(d.begin(),d.end(),0);positions.fill(0);}
    std::pair<float,float> tick(float x){
        float taps[4]; for(int i=0;i<4;i++)taps[i]=delay[i][positions[i]];
        float sum=(taps[0]+taps[1]+taps[2]+taps[3])*.5f;
        for(int i=0;i<4;i++){delay[i][positions[i]]=x*.3f+.67f*(sum-taps[i]);positions[i]=(positions[i]+1)%delay[i].size();}
        return {(taps[0]+taps[2])*.5f,(taps[1]+taps[3])*.5f};
    }
};
struct Mix {
    std::vector<Clip> clips; std::vector<Note> notes;
    std::map<int,std::vector<int16_t>> piano; std::array<Bus,8> buses; Room room;
    double beat=24000;int pulseCount=4;bool click=false,compound=false;int calibrating=0;
    float pianoGain=.55f, master=1.f, envelope=1.f;
    std::atomic<int> reduction{0};
    Frame punch=0,countFrames=0;
    Frame nextFrame=INT64_MIN;
    StereoBlock ahead{};
    void reset(){nextFrame=INT64_MIN;envelope=1;room.reset();for(auto &bus:buses)bus.reset();reduction=0;}
    void raw(Frame start,StereoBlock &out){
        out.fill(0);std::array<std::array<float,block>,6> lanes{};
        std::array<int16_t,block*2> tmp{};
        for(auto &c:clips){
            Frame a=std::max(start,c.at),b=std::min(start+block,c.at+c.length);
            if(a>=b)continue;
            int channels=c.track==7?2:1;
            Frame relative=a-c.at;size_t count=(b-a)*channels;
            if(fseeko(c.source.get(),44+2*channels*(relative+c.offset),SEEK_SET)||fread(tmp.data(),2,count,c.source.get())!=count)throw std::runtime_error("ev_ui_audio_incompleto");
            for(int i=0;i<b-a;i++){int t=int(a-start)+i;
                if(channels==2){out[2*t]+=tmp[2*i]*c.gain*buses[7].left*1.41421356f;out[2*t+1]+=tmp[2*i+1]*c.gain*buses[7].right*1.41421356f;}
                else{Frame pos=relative+i;float ramp=std::min({1.f,float(pos+1)/std::max<Frame>(1,c.fadeIn),float(c.length-pos)/std::max<Frame>(1,c.fadeOut)});
                    lanes[c.track][t]+=tmp[i]*c.gain*ramp;}
            }
        }
        for(const auto &note:notes){
            constexpr int release=7200;Frame a=std::max(start,note.at),b=std::min(start+block,note.at+note.length+release);
            if(a>=b||piano.empty())continue;
            auto it=piano.lower_bound(note.midi);
            if(it==piano.end()||(it!=piano.begin()&&note.midi-std::prev(it)->first<it->first-note.midi))--it;
            const auto &sample=it->second;double speed=.5*std::exp2((note.midi-it->first)/12.0);
            for(Frame t=a;t<b;t++){Frame age=t-note.at;double x=age*speed;size_t k=size_t(x);if(k+1>=sample.size())break;
                float val=sample[k]+(sample[k+1]-sample[k])*float(x-k);
                lanes[5][t-start]+=val*(1-std::max<Frame>(0,age-note.length)/float(release))*pianoGain;}
        }
        for(int i=0;i<block;i++){float send=0;
            for(int t=0;t<6;t++){auto &bus=buses[t];float x=bus.process(lanes[t][i]);out[2*i]+=x*bus.left;out[2*i+1]+=x*bus.right;send+=x*bus.send;}
            auto wet=room.tick(send);out[2*i]+=wet.first;out[2*i+1]+=wet.second;
            double guide=0;
            if(calibrating){int j=int((start+i)%24000);if(calibrating==1){j=-1;for(int pulse:{24000,54240,89280,129120,170400})if(start+i>=pulse&&start+i<pulse+960){j=int(start+i-pulse);break;}}
                if(start+i>=24000&&j>=0&&j<960){double time=j/double(rate);guide=4200*std::sin(tau*(500*time+25000*time*time))*std::sin(3.14159265*j/960);}}
            else if((countFrames>0 && start+i>=punch-countFrames && start+i<punch)||(click && start+i>=0)){
                Frame tickFrame=start+i;
                if(countFrames>0 && tickFrame>=punch-countFrames && tickFrame<punch)tickFrame-=punch-countFrames;
                double step=compound?beat/3:beat;Frame pulse=Frame(std::floor(tickFrame/step));double dt=(tickFrame-pulse*step)/rate;
                int inBar=pulse%(compound?6:pulseCount);if(dt<.027)guide=4600*std::sin(tau*(inBar==0?1710:compound&&inBar%3?750:1140)*dt)*std::exp(-dt*161)*(compound&&inBar%3?.35:1);}
            out[2*i]=(out[2*i]+guide)*master;out[2*i+1]=(out[2*i+1]+guide)*master;}
    }
    static float safeGain(const StereoBlock &s){
        float peak=1;for(float x:s)peak=std::max(peak,std::abs(x));
        return std::min(1.f,29204.f/peak);
    }
    void render(Frame start,int n,int16_t *out){
        if(nextFrame!=start){reset();raw(start,ahead);}
        StereoBlock current=ahead;raw(start+block,ahead);nextFrame=start+block;
        float safe=safeGain(current),future=safeGain(ahead);
        float initial=std::min(envelope,safe);
        float end=std::min({safe,future,initial+(1-initial)*.095f});
        reduction=int(-200*std::log10(std::max(.0001f,std::min(initial,end))));
        for(int i=0;i<n;i++){float g=initial+(end-initial)*(i+1)/block;out[2*i]=pcm(current[2*i]*g);out[2*i+1]=pcm(current[2*i+1]*g);}
        envelope=end;
    }
};
}
