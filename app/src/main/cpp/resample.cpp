#include "audio.hpp"
using namespace studio;
// Windowed sinc resampling of canonical stereo PCM in bounded blocks.
JNI_STUDIO(resample)(JNIEnv *e,jobject,jstring from,jstring to,jint hz)->jlong{
    try{if(hz<8000||hz>384000)throw std::runtime_error("ev_ui_frecuencia_de_la_base_invalida");
        auto src=file(str(e,from),"rb"),dst=file(str(e,to),"wb");fseeko(src.get(),0,SEEK_END);Frame samples=ftello(src.get())/4;
        Frame frames=std::llround(samples*double(rate)/hz);if(frames<1)throw std::runtime_error("ev_ui_el_archivo_esta_vacio");
        wav(dst.get(),frames,2);rewind(src.get());std::vector<int16_t> in;std::array<int16_t,2048> out{};
        for(Frame at=0;at<frames;at+=1024){int n=std::min<Frame>(1024,frames-at);double step=hz/double(rate);
            Frame first=std::max<Frame>(0,Frame(at*step)-16), last=std::min(samples,Frame((at+n)*step)+17);
            in.resize((last-first)*2);fseeko(src.get(),first*4,SEEK_SET);if(fread(in.data(),4,last-first,src.get())!=size_t(last-first))throw std::runtime_error("ev_ui_pcm_incompleto");
            for(int i=0;i<n;i++){double pos=(at+i)*step;Frame mid=Frame(pos);double l=0,r=0,total=0;
                if(hz==rate){out[i*2]=in[2*(mid-first)];out[i*2+1]=in[2*(mid-first)+1];continue;}
                double cutoff=std::min(1.,1./step)*.97;
                for(Frame j=std::max(first,mid-15);j<std::min(last,mid+17);j++){double x=j-pos;if(std::abs(x)>=16)continue;
                    double w=(.5+.5*std::cos(3.14159265359*x/16))*(std::abs(x)<1e-10?cutoff:std::sin(3.14159265359*cutoff*x)/(3.14159265359*x));
                    total+=w;l+=w*in[2*(j-first)];r+=w*in[2*(j-first)+1];}
                out[2*i]=pcm(l/total);out[2*i+1]=pcm(r/total);}
            writeAll(dst.get(),out.data(),n*4);}
        if(fflush(dst.get()))throw std::runtime_error("ev_ui_falta_espacio_para_la_base");
        return frames;
    }catch(const std::exception &err){fail(e,err);return 0;}
}
