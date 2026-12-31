#include <jni.h>
#include <stdint.h>
#include <stddef.h>

extern double eta_update(double,int64_t,int32_t),eta_learn(double,double);
extern int64_t eta_remaining(double,int32_t,int64_t);
JNIEXPORT jdouble JNICALL Java_com_n2k02_pbar_NativeApp_etaUpdate(JNIEnv *env,jclass c,jdouble old,jlong elapsed,jint delta){(void)env;(void)c;return eta_update(old,elapsed,delta);}
JNIEXPORT jlong JNICALL Java_com_n2k02_pbar_NativeApp_etaRemaining(JNIEnv *env,jclass c,jdouble speed,jint p,jlong e){(void)env;(void)c;return eta_remaining(speed,p,e);}
JNIEXPORT jdouble JNICALL Java_com_n2k02_pbar_NativeApp_etaLearn(JNIEnv *env,jclass c,jdouble p,jdouble v){(void)env;(void)c;return eta_learn(p,v);}
