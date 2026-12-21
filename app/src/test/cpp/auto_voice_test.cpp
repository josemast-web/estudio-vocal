#include "audio.hpp"
#include "mixer.hpp"
#include <cassert>
#include <random>
namespace studio { int autoVoice(FILE *,FILE *,Frame,Frame); }
using namespace studio;

static std::pair<std::vector<int16_t>,double> render(const std::vector<int16_t> &source) {
    File input(tmpfile(),fclose), output(tmpfile(),fclose);
    assert(input && output);
    wav(input.get(),source.size()+16);
    std::array<int16_t,16> prefix{};
    prefix.fill(30000);
    writeAll(input.get(),prefix.data(),32);
    writeAll(input.get(),source.data(),source.size()*2);
    int gain=autoVoice(input.get(),output.get(),16,source.size());
    if (!gain) return {{},0};
    assert(ftell(output.get())==44+long(source.size()*2));
    fseek(output.get(),44,SEEK_SET);
    std::vector<int16_t> data(source.size());
    assert(fread(data.data(),2,data.size(),output.get())==data.size());
    return {data,gain*.001};
}

static double rms(const std::vector<int16_t> &data,int first,int last) {
    double energy=0;
    for (int i=first;i<last;i++) energy+=double(data[i])*data[i];
    return std::sqrt(energy/(last-first));
}

int main() {
    for (int n:{1,3,9,479,480,481,485,490,960,966}) {
        assert(render(std::vector<int16_t>(n,0)).second==0);
        assert(render(std::vector<int16_t>(n,2500)).first.size()==size_t(n));
    }
    std::mt19937 random(17);
    std::vector<int16_t> voice(rate*2+137);
    for (size_t i=0;i<voice.size();i++) {
        voice[i]=int(random()%301)-150;
        if (i>=rate/2) voice[i]+=int(4500*std::sin(tau*220*i/rate));
    }
    std::vector<int16_t> background(voice.begin(),voice.begin()+rate/2);
    auto [quiet,quietGain]=render(background);
    assert(quietGain<=1 && rms(quiet,0,rate/2)*quietGain<rms(background,0,rate/2));
    for (int i:{479,480,481,15000,rate+1234}) voice[i]=30000;
    auto [out,gain]=render(voice);
    double level=rms(out,rate,2*rate)*gain;
    double room=rms(out,rate/4,rate/2)/rms(voice,rate/4,rate/2);
    printf("RMS %.2f dBFS, room %.2f dB, gain %.3f\n",20*log10(level/32768),20*log10(room),gain);
    assert(level>3700 && level<4500 && room<.7);
    assert(std::abs(out[479])<500 && std::abs(out[481])<500 && std::abs(out[15000])<500);
    assert(std::abs(out[rate+1234])<6000);
    for (int16_t x:out) assert(std::abs(int(x))*gain<=29204);
    for (int i=0;i<rate;i++) voice[i]=int16_t(31000*std::sin(tau*220*i/rate));
    voice[rate/2]=32760;
    auto [loud,trim]=render(voice);
    for (int16_t x:loud) assert(std::abs(int(x))*trim<=29204);
    // One count-in bar, including compound meter, even with the session click off.
    for (int meter:{3,4,6}) {
        Mix mix;
        mix.beat=rate*60./137;
        mix.compound=meter==6;
        mix.pulseCount=meter;
        double step=mix.beat/(mix.compound?3:1);
        mix.punch=12345;
        mix.countFrames=std::llround(step*meter);
        StereoBlock data{};
        for (int i=0;i<meter;i++) {
            mix.raw(mix.punch-mix.countFrames+std::llround(step*i),data);
            assert(std::abs(data[10])>100);
        }
        mix.raw(mix.punch,data);
        for (float x:data) assert(x==0);
    }
}
