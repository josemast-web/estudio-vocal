#pragma once
#include <jni.h>
#include <algorithm>
#include <array>
#include <atomic>
#include <cmath>
#include <cstdio>
#include <cstdint>
#include <cstring>
#include <memory>
#include <stdexcept>
#include <string>
#include <thread>
#include <vector>
namespace studio {
constexpr int rate=48000, block=480;
using Frame=int64_t;
using File=std::unique_ptr<FILE, decltype(&fclose)>;
inline File file(const std::string &p,const char *mode){
    File f(fopen(p.c_str(),mode), fclose);
    if(!f) throw std::runtime_error("ev_ui_no_se_pudo_abrir_el_archivo_de_audio");
    return f;
}
inline std::string str(JNIEnv *e,jstring s){
    const char *chars=e->GetStringUTFChars(s,nullptr);
    if(!chars) throw std::runtime_error("ev_ui_memoria_insuficiente");
    std::string r(chars); e->ReleaseStringUTFChars(s,chars); return r;
}
inline void fail(JNIEnv *e,const std::exception &err){if(!e->ExceptionCheck())e->ThrowNew(e->FindClass("java/io/IOException"),err.what());}
inline void writeAll(FILE *f,const void *p,size_t bytes){if(fwrite(p,1,bytes,f)!=bytes)throw std::runtime_error("ev_ui_espacio_insuficiente_al_guardar_audio");}
inline void wav(FILE *f,Frame frames,int channels=1){
    if(frames>2147483600LL/channels)throw std::runtime_error("ev_ui_la_toma_supera_la_capacidad_de_wav");
    uint32_t size=frames*2*channels,formatSize=16,total=size+36,hz=rate,bytes=rate*2*channels;
    uint16_t one=1,ch=channels,align=2*channels,bits=16;
    if(fseeko(f,0,SEEK_SET))throw std::runtime_error("ev_ui_error_al_escribir_wav");
    writeAll(f,"RIFF",4);writeAll(f,&total,4);writeAll(f,"WAVEfmt ",8);writeAll(f,&formatSize,4);
    writeAll(f,&one,2);writeAll(f,&ch,2);writeAll(f,&hz,4);writeAll(f,&bytes,4);
    writeAll(f,&align,2);writeAll(f,&bits,2);writeAll(f,"data",4);writeAll(f,&size,4);
}
inline int16_t pcm(float v){return int16_t(std::lrint(std::clamp(v,-32768.f,32767.f)));}
inline std::vector<int64_t> longs(JNIEnv *e,jlongArray a){
    std::vector<jlong> v(e->GetArrayLength(a));if(!v.empty())e->GetLongArrayRegion(a,0,v.size(),v.data());return {v.begin(),v.end()};
}
}
#define JNI_STUDIO(name) extern "C" JNIEXPORT auto JNICALL Java_local_estudiovocal_Native_##name
