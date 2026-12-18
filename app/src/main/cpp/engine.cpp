#include "audio.hpp"
#include <oboe/Oboe.h>
#include <lame.h>
#include <chrono>
#include <unistd.h>
#include "mixer.hpp"
#include "guide.hpp"
#include <ebur128.h>
namespace {
using namespace studio;
std::unique_ptr<Mix> mix;
struct Ring {
    static constexpr unsigned cap=65536;
    std::array<int16_t,cap> data{}; std::atomic<unsigned> read{0},write{0};
    unsigned used()const{return write.load()-read.load();}
    unsigned push(const int16_t *src,unsigned n){unsigned w=write.load();n=std::min(n,cap-(w-read.load()));for(unsigned i=0;i<n;i++)data[(w+i)%cap]=src[i];write.store(w+n);return n;}
    unsigned discard(uint64_t wanted){
        const unsigned r=read.load();
        const unsigned take=unsigned(std::min<uint64_t>(wanted,write.load()-r));
        read.store(r+take);return take;
    }
    unsigned pop(int16_t *dest,unsigned n){unsigned r=read.load();n=std::min(n,write.load()-r);for(unsigned i=0;i<n;i++)dest[i]=data[(r+i)%cap];read.store(r+n);return n;}
};
struct RouteWatch:oboe::AudioStreamRoutingCallback{
    std::atomic<int> current{-1};std::atomic<bool> changed{false};
    void onRoutingChanged(oboe::AudioStream*,const int32_t* ids,int32_t n) override{
        int next=n>0?ids[0]:0, prior=current.exchange(next);if(prior>0&&prior!=next)changed=true;
    }
};
class Session:public oboe::AudioStreamDataCallback {
public:
    Ring input,output;
    std::shared_ptr<RouteWatch> inRoute=std::make_shared<RouteWatch>(),outRoute=std::make_shared<RouteWatch>();
    std::shared_ptr<oboe::AudioStream> mic,speaker;
    File recording{nullptr,fclose};std::thread worker;
    std::atomic<bool> quit{false};std::atomic<int> fault{0};
    uint64_t staleSamples=0;
    std::atomic<Frame> missedGuideFrames{0};std::atomic<Frame> position{0};
    std::atomic<int> meter{0};Frame written=0,start=0,produced=0;
    Frame correction=0,discardInput=0,loopA=0,loopB=0;
    int guidePercent=100,expectedOutput=0;
    std::array<Frame,9> offsets{};
    unsigned stampCount=0;
    oboe::DataCallbackResult onAudioReady(oboe::AudioStream *s,void *data,int32_t n)override{
        auto *p=static_cast<int16_t*>(data);
        if(s->getDirection()==oboe::Direction::Input){
            if(input.push(p,n)!=unsigned(n))fault=1;
            int peak=0;for(int i=0;i<n;i++)peak=std::max(peak,std::abs(int(p[i])));int prior=meter.load();while(prior<peak&&!meter.compare_exchange_weak(prior,peak)){}
        }else{
            const unsigned count=unsigned(n)*2;
            // Keep the guide on the frame clock even if this output callback needs silence.
            if(staleSamples)staleSamples-=output.discard(staleSamples);
            const unsigned got=staleSamples?0:output.pop(p,count);
            if(got<count){
                const unsigned gap=count-got;
                memset(p+got,0,gap*sizeof(*p));staleSamples+=gap;missedGuideFrames+=gap/2;
            }
            position+=n;
        }
        return oboe::DataCallbackResult::Continue;
    }
    void open(std::shared_ptr<oboe::AudioStream> &s,oboe::Direction direction){
        oboe::AudioStreamBuilder b;
        b.setDirection(direction)->setChannelCount(direction==oboe::Direction::Input?1:2)->setSampleRate(rate)->setFormat(oboe::AudioFormat::I16)
        ->setFormatConversionAllowed(true)->setSampleRateConversionQuality(oboe::SampleRateConversionQuality::Medium)
        ->setPerformanceMode(oboe::PerformanceMode::LowLatency)->setDataCallback(this);
        if(direction==oboe::Direction::Input)b.setInputPreset(oboe::InputPreset::Unprocessed);
        auto route=direction==oboe::Direction::Input?inRoute:outRoute;
        if(oboe::OboeExtensions::isRoutingChangedCallbackSupported())b.setRoutingCallback(route);
        if(b.openStream(s)!=oboe::Result::OK)throw std::runtime_error("ev_ui_android_no_pudo_abrir_el_dispositivo_de_audio");

    }
    void capture(){
        std::array<int16_t,block> temp{};
        while(unsigned n=input.pop(temp.data(),block)){const unsigned skip=unsigned(std::min<Frame>(n,discardInput));discardInput-=skip;
            if(n>skip){writeAll(recording.get(),temp.data()+skip,(n-skip)*2);written+=n-skip;}}
    }
    void fill(int maxBlocks){
        std::array<int16_t,block*2> temp{};
        while(maxBlocks-->0 && output.used()<rate/2 && !quit){
            int frames=renderGuide(*mix,start+produced,loopA,loopB,guidePercent,temp.data());
            output.push(temp.data(),frames*2);produced+=frames;
        }
    }
    void timestamps(){
        if(!mic||!speaker)return;
        auto i=mic->getTimestamp(CLOCK_MONOTONIC),o=speaker->getTimestamp(CLOCK_MONOTONIC);
        if(i&&o){
            auto a=i.value(),b=o.value();
            double delta=(a.timestamp-b.timestamp)*rate/1e9 - (a.position-b.position);
            if(std::abs(delta)<rate*1.5){
                offsets[stampCount++%offsets.size()]=std::llround(delta);
                auto stable=offsets;
                size_t n=std::min<size_t>(stampCount,stable.size());
                std::sort(stable.begin(),stable.begin()+n);
                correction=stable[n/2];
            }
        }
    }
    void begin(Frame at,const std::string &path,Frame lead=0,Frame count=0){
        mix->punch=at;mix->countFrames=count;mix->reset();discardInput=lead;
        start=at-lead; open(speaker,oboe::Direction::Output);
        if(!path.empty()){recording=file(path,"wb");wav(recording.get(),0);fflush(recording.get());open(mic,oboe::Direction::Input);}
        // The preflight output may have disappeared before the service opened the stream.
        if(expectedOutput>0 && speaker->getDeviceId()!=expectedOutput)guidePercent=0;
        fill(32);
        if(speaker->requestStart()!=oboe::Result::OK || (mic&&mic->requestStart()!=oboe::Result::OK))throw std::runtime_error("ev_ui_no_se_pudo_iniciar_el_audio");
        worker=std::thread([this]{
            try{int cycles=0;while(!quit&&!fault){if(mic)capture();fill(8);
                if(++cycles%40==0){timestamps();if(inRoute->changed||outRoute->changed||speaker->getState()==oboe::StreamState::Disconnected||(mic&&mic->getState()==oboe::StreamState::Disconnected))fault=2;}
                std::this_thread::sleep_for(std::chrono::milliseconds(3));}
            }catch(...){fault=3;}
        });
    }
    void stop(){
        quit=true;if(worker.joinable())worker.join();
        if(mic){mic->stop();mic->close();mic.reset();}
        if(speaker){speaker->stop();speaker->close();speaker.reset();}
        if(recording){capture();wav(recording.get(),written);if(fflush(recording.get()))throw std::runtime_error("ev_ui_error_al_guardar_2");recording.reset();}
    }
    ~Session(){try{stop();}catch(...){}}
};
std::unique_ptr<Session> live;
}
using namespace studio;
JNI_STUDIO(prepare)(JNIEnv *e,jobject,jobjectArray paths,jlongArray clipData,jlongArray eventData,jstring sampleDir,jint bpm,jint meter,jboolean click,jint pgain,jlongArray settings,jint master,jint calibration)->void{
    try{
        if(live)throw std::runtime_error("ev_ui_hay_una_toma_en_curso");
        auto next=std::make_unique<Mix>(); auto c=longs(e,clipData),v=longs(e,eventData);
        if(c.size()!=size_t(e->GetArrayLength(paths))*8 || v.size()%3)throw std::runtime_error("ev_ui_sesion_invalida");
        for(size_t i=0;i<c.size();i+=8){
            auto p=(jstring)e->GetObjectArrayElement(paths,i/8);auto f=file(str(e,p),"rb");e->DeleteLocalRef(p);
            next->clips.push_back({std::move(f),c[i],c[i+1],c[i+2],c[i+3],c[i+4],float(c[i+5]*c[i+6])/1000000.f,int(c[i+7])});
        }
        for(size_t i=0;i<v.size();i+=3)next->notes.push_back({v[i],v[i+1],int(v[i+2])});
        auto dir=str(e,sampleDir);
        for(int key=21;key<=108;key++){File f(fopen((dir+"/"+std::to_string(key)+".pcm").c_str(),"rb"),fclose);if(!f)continue;
            fseek(f.get(),0,SEEK_END);size_t count=ftell(f.get())/2;rewind(f.get());auto &sample=next->piano[key];sample.resize(count);
            if(fread(sample.data(),2,count,f.get())!=count)throw std::runtime_error("ev_ui_piano_incompleto");}
        if(next->piano.empty())throw std::runtime_error("ev_ui_faltan_las_muestras_de_piano");
        auto cfg=longs(e,settings);if(cfg.size()!=24)throw std::runtime_error("ev_ui_configuracion_de_mezcla_invalida");
        for(int i=0;i<8;i++){auto &bus=next->buses[i];double angle=(100+cfg[3*i])*tau/800;
            bus.left=std::cos(angle);bus.right=std::sin(angle);bus.preset=cfg[3*i+1];bus.send=cfg[3*i+2]/100.f;}
        next->master=master/1000.f;next->calibrating=calibration;
        next->beat=60.0*rate/std::max(1,bpm);next->pulseCount=meter;next->compound=meter==6;
        next->click=click&&meter>0;next->pianoGain=pgain/1000.f*.52f;mix=std::move(next);
    }catch(const std::exception &err){fail(e,err);}
}
JNI_STUDIO(start)(JNIEnv *e,jobject,jlong at,jstring path)->void{
    try{if(live||!mix)throw std::runtime_error("ev_ui_transporte_ocupado");auto s=std::make_unique<Session>();s->begin(at,str(e,path));live=std::move(s);}catch(const std::exception &err){fail(e,err);}
}
JNI_STUDIO(startTake)(JNIEnv *e,jobject,jlong at,jstring path,jlong lead,jlong count,jlong loopA,jlong loopB,jint volume,jint expected)->void{
    try{if(live||!mix||count<0||lead<count)throw std::runtime_error("ev_ui_transporte_ocupado");
        auto s=std::make_unique<Session>();s->loopA=loopA;s->loopB=loopB;
        s->guidePercent=std::clamp(int(volume),0,100);s->expectedOutput=expected;
        s->begin(at,str(e,path),lead,count);live=std::move(s);}
    catch(const std::exception &err){fail(e,err);}
}
JNI_STUDIO(status)(JNIEnv *,jobject,jint what)->jlong{
    if(!live)return 0;
    if(what==0)return live->position.load();
    if(what==1)return live->meter.exchange(0);
    if(what==3)return mix->reduction.load();
    if(what==4)return live->mic?live->mic->getDeviceId():0;
    if(what==5)return live->speaker?live->speaker->getDeviceId():0;
    if(what==6&&live->speaker){auto t=live->speaker->getTimestamp(CLOCK_MONOTONIC);if(t){timespec now{};clock_gettime(CLOCK_MONOTONIC,&now);
        return t.value().position+std::llround((now.tv_sec*1000000000LL+now.tv_nsec-t.value().timestamp)*rate/1e9);}}
    if(what==6)return live->position.load();
    if(what==7)return live->missedGuideFrames.load();
    if(what==8)return live->guidePercent;
    return live->fault.load();
}
JNI_STUDIO(stop)(JNIEnv *e,jobject)->jlong{
    try{auto s=std::move(live);if(!s)return 0;s->stop();return s->correction;}catch(const std::exception &err){fail(e,err);return 0;}
}
JNI_STUDIO(checkGuide)(JNIEnv *e,jobject,jstring input,jstring output,jlong frames,jlong at,jlong lead,jlong count,jlong loopA,jlong loopB,jint volume,jlong correction)->jint{
    try{
        if(!mix||live||frames<1||volume<1||volume>100||lead<count||count<0)
            throw std::runtime_error("ev_ui_transporte_ocupado");
        return inspectGuide(*mix,str(e,input),str(e,output),frames,at,lead,count,loopA,loopB,volume,correction);
    }catch(const std::exception &err){fail(e,err);return 0;}
}
namespace {
struct Meter {
    ebur128_state *state;
    explicit Meter(int channels):state(ebur128_init(channels,rate,EBUR128_MODE_I|EBUR128_MODE_TRUE_PEAK|EBUR128_MODE_HISTOGRAM)){if(!state)throw std::bad_alloc();}
    ~Meter(){ebur128_destroy(&state);}
    double peak(int ch){double p=0;for(int i=0;i<ch;i++){double v=0;ebur128_true_peak(state,i,&v);p=std::max(p,v);}return p;}
};
void downmix(int16_t *buf,int n,int channels){if(channels==1)for(int i=0;i<n;i++)buf[i]=int16_t((int(buf[2*i])+buf[2*i+1])/2);}
}
JNI_STUDIO(segmentLufs)(JNIEnv *e,jobject,jlong at,jlong count)->jdouble{
    try{
        if(!mix||live)throw std::runtime_error("ev_ui_transporte_ocupado");
        Meter meter(2);mix->reset();std::array<int16_t,block*2> buffer{};
        for(Frame pos=0;pos<std::max<Frame>(count,rate/2);pos+=block){
            buffer.fill(0);int n=int(std::min<Frame>(block,std::max<Frame>(count-pos,0)));
            if(n)mix->render(at+pos,n,buffer.data());ebur128_add_frames_short(meter.state,buffer.data(),block);
        }
        double lufs=0;ebur128_loudness_global(meter.state,&lufs);mix->reset();return lufs;
    }catch(const std::exception &err){fail(e,err);return -100;}
}
JNI_STUDIO(filePeak)(JNIEnv *e,jobject,jstring path)->jdouble{
    try{auto f=file(str(e,path),"rb");fseek(f.get(),44,SEEK_SET);Meter meter(2);std::array<int16_t,block*2> buf{};
        while(size_t n=fread(buf.data(),4,block,f.get()))ebur128_add_frames_short(meter.state,buf.data(),n);
        return meter.peak(2);
    }catch(const std::exception &err){fail(e,err);return 0;}
}
JNI_STUDIO(exportMix)(JNIEnv *e,jobject,jstring path,jlong frames,jboolean mp3,jint channels,jint bitrate,jboolean streaming,jdouble trim)->void{
    try{
        if(!mix||live||frames<=0||(channels!=1&&channels!=2))throw std::runtime_error("ev_ui_mezcla_vacia_u_ocupada");
        std::array<int16_t,block*2> buf{};double gain=1;
        if(streaming){Meter meter(channels);mix->reset();
            for(Frame pos=0;pos<frames;pos+=block){int n=std::min<Frame>(block,frames-pos);mix->render(pos,n,buf.data());downmix(buf.data(),n,channels);
                if(ebur128_add_frames_short(meter.state,buf.data(),n))throw std::runtime_error("ev_ui_error_al_medir_lufs");}
            double lufs=0;ebur128_loudness_global(meter.state,&lufs);double peak=meter.peak(channels);
            if(peak>0){double target=std::isfinite(lufs)?std::pow(10.,(-14-lufs)/20):1;gain=std::min(target,.8909/peak);}
        }
        mix->reset();gain*=trim;
        auto f=file(str(e,path),"wb");
        std::unique_ptr<lame_global_flags,decltype(&lame_close)> encoder(nullptr,lame_close);
        if(mp3){encoder.reset(lame_init());if(!encoder)throw std::bad_alloc();
            auto h=encoder.get();lame_set_in_samplerate(h,rate);lame_set_out_samplerate(h,rate);lame_set_num_channels(h,channels);
            lame_set_mode(h,channels==1?MONO:JOINT_STEREO);lame_set_VBR(h,vbr_off);lame_set_brate(h,bitrate);lame_set_quality(h,3);lame_set_bWriteVbrTag(h,0);
            if(lame_init_params(h)<0)throw std::runtime_error("ev_ui_error_al_iniciar_mp3");
        }else wav(f.get(),frames,channels);
        std::array<unsigned char,8192> bytes{};auto put=[&](int n){if(n<0)throw std::runtime_error("ev_ui_error_mp3");writeAll(f.get(),bytes.data(),n);};
        for(Frame pos=0;pos<frames;pos+=block){int n=std::min<Frame>(block,frames-pos);mix->render(pos,n,buf.data());downmix(buf.data(),n,channels);
            for(int i=0;i<n*channels;i++)buf[i]=pcm(buf[i]*gain);
            if(!mp3)writeAll(f.get(),buf.data(),n*channels*2);
            else if(channels==2)put(lame_encode_buffer_interleaved(encoder.get(),buf.data(),n,bytes.data(),bytes.size()));
            else put(lame_encode_buffer(encoder.get(),buf.data(),buf.data(),n,bytes.data(),bytes.size()));}
        if(mp3)put(lame_encode_flush(encoder.get(),bytes.data(),bytes.size()));
        if(fflush(f.get()))throw std::runtime_error("ev_ui_no_se_pudo_completar_la_exportacion");
    }catch(const std::exception &err){fail(e,err);}
}
