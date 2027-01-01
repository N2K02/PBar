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
