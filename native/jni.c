#include <jni.h>
#include <stdint.h>
#include <stddef.h>

extern double eta_update(double,int64_t,int32_t),eta_learn(double,double);
extern int64_t eta_remaining(double,int32_t,int64_t);
JNIEXPORT jdouble JNICALL Java_com_n2k02_pbar_NativeApp_etaUpdate(JNIEnv *env,jclass c,jdouble old,jlong elapsed,jint delta){(void)env;(void)c;return eta_update(old,elapsed,delta);}
JNIEXPORT jlong JNICALL Java_com_n2k02_pbar_NativeApp_etaRemaining(JNIEnv *env,jclass c,jdouble speed,jint p,jlong e){(void)env;(void)c;return eta_remaining(speed,p,e);}
JNIEXPORT jdouble JNICALL Java_com_n2k02_pbar_NativeApp_etaLearn(JNIEnv *env,jclass c,jdouble p,jdouble v){(void)env;(void)c;return eta_learn(p,v);}

extern int32_t notification_text_percent(const uint16_t*,size_t);
extern int32_t notification_read_progress(int32_t,int32_t,int32_t,int32_t,int32_t);
JNIEXPORT jint JNICALL Java_com_n2k02_pbar_NativeApp_readProgress(JNIEnv *env,jclass cls,jint max,jint progress,jint flags,jint timer,jobjectArray texts){
 (void)cls;if(!texts||flags<0||flags>31)return -2;
 jsize n=(*env)->GetArrayLength(env,texts); if(n<0||n>16)return -2;
 jint text=-1;
 if(!(flags&9)&&max<=0&&(flags&6)) {
  jchar buffer[4096];size_t total=0;
  for(jsize i=0;i<n;i++){
   jstring value=(jstring)(*env)->GetObjectArrayElement(env,texts,i);
   if(!value||(*env)->ExceptionCheck(env))return -2;
   jsize len=(*env)->GetStringLength(env,value);
   if(len<0||len>4096||total+(size_t)len>8192){(*env)->DeleteLocalRef(env,value);return -2;}
   total+=(size_t)len;
   (*env)->GetStringRegion(env,value,0,len,buffer);(*env)->DeleteLocalRef(env,value);
   if((*env)->ExceptionCheck(env))return -2;
   text=notification_text_percent(buffer,(size_t)len);if(text!=-1)break;
  }
 }
 return notification_read_progress(max,progress,flags,timer,text);
}

extern int64_t overlay_frame_plan(int32_t,int64_t,int64_t,int32_t,int64_t,int64_t,int64_t,int64_t,int64_t,int64_t,float,float,int64_t,int32_t);
JNIEXPORT jlong JNICALL Java_com_n2k02_pbar_NativeApp_planFrame(JNIEnv *env,jclass cls,jint flags,jlong now,jlong demo,jint progress,jlong remaining,jlong timerDuration,jlong timerAnchor,jlong mediaPosition,jlong mediaDuration,jlong mediaAnchor,jfloat speed,jfloat correction,jlong correctionAnchor,jint pixels){
 (void)env;(void)cls;return overlay_frame_plan(flags,now,demo,progress,remaining,timerDuration,timerAnchor,mediaPosition,mediaDuration,mediaAnchor,speed,correction,correctionAnchor,pixels);
}

extern int32_t parse_timer_key(const uint16_t*,size_t,int64_t*,size_t);
JNIEXPORT jint JNICALL Java_com_n2k02_pbar_NativeApp_parseTimer(JNIEnv *env,jclass cls,jstring key,jlongArray output){
 (void)cls;if(!key||!output||(*env)->GetArrayLength(env,output)!=3)return -1;
 jsize n=(*env)->GetStringLength(env,key);if(n<0||n>4096)return -1;
 jchar text[4096];int64_t state[3];(*env)->GetStringRegion(env,key,0,n,text);
 if((*env)->ExceptionCheck(env))return -1;
 jint code=parse_timer_key(text,(size_t)n,state,3);
 if(code==1){jlong result[3]={(jlong)state[0],(jlong)state[1],(jlong)state[2]};(*env)->SetLongArrayRegion(env,output,0,3,result);}
 return (*env)->ExceptionCheck(env)?-1:code;
}

extern int64_t timer_tick_plan(int64_t,int64_t,int64_t,int64_t,int32_t);
JNIEXPORT jlong JNICALL Java_com_n2k02_pbar_NativeApp_planTimerTick(JNIEnv *env,jclass cls,jlong remaining,jlong anchor,jlong total,jlong now,jboolean interactive){
 (void)env;(void)cls;return timer_tick_plan(remaining,anchor,total,now,interactive?1:0);
}

extern int32_t eta_session_add(int64_t*,double,int64_t,int32_t);
JNIEXPORT jint JNICALL Java_com_n2k02_pbar_NativeApp_etaSessionAdd(JNIEnv *env,jclass cls,jlongArray state,jdouble learned,jlong now,jint percent) {
    (void)cls;
    if (!state || (*env)->GetArrayLength(env,state)!=6) return -1;
    jlong data[6]; (*env)->GetLongArrayRegion(env,state,0,6,data);
    if ((*env)->ExceptionCheck(env)) return -1;
    int64_t snapshot[6]; for (int i=0;i<6;i++) snapshot[i]=data[i];
    int32_t result=eta_session_add(snapshot,learned,now,percent);
    if (result==1) { for(int i=0;i<6;i++) data[i]=snapshot[i]; (*env)->SetLongArrayRegion(env,state,0,6,data); }
    return (*env)->ExceptionCheck(env)?-1:result;
}

extern int64_t eta_session_remaining(const int64_t*,int64_t,int32_t);
extern double eta_session_observed(const int64_t*);
static int eta_snapshot(JNIEnv *env,jlongArray state,int64_t out[6]){
    if(!state||(*env)->GetArrayLength(env,state)!=6)return 0;
    jlong data[6];(*env)->GetLongArrayRegion(env,state,0,6,data);
    if((*env)->ExceptionCheck(env))return 0;
    for(int i=0;i<6;i++)out[i]=data[i];
    return 1;
}
JNIEXPORT jlong JNICALL Java_com_n2k02_pbar_NativeApp_etaSessionRemaining(JNIEnv *env,jclass c,jlongArray state,jlong now,jboolean seeded){
    (void)c;int64_t data[6];if(!eta_snapshot(env,state,data)) return -2;
    return eta_session_remaining(data,now,seeded);
}
JNIEXPORT jdouble JNICALL Java_com_n2k02_pbar_NativeApp_etaSessionObserved(JNIEnv *env,jclass c,jlongArray state){
    (void)c;int64_t data[6];if(!eta_snapshot(env,state,data)) return -1.0;
    return eta_session_observed(data);
}
