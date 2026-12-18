#include "rnnoise.h"
#define API __attribute__((visibility("default")))
API void *modern_create(void){ return rnnoise_create(0); }
API void modern_free(void *state){rnnoise_destroy(state);}
API void modern_process(void *state,float *out,const float *in){rnnoise_process_frame(state,out,in);}
