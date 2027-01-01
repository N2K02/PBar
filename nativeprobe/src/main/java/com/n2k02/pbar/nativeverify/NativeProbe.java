package com.n2k02.pbar.nativeverify;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.os.Bundle;
import android.util.Log;

/** Isolated test APK: no product classes, libraries or third-party runner. */
public final class NativeProbe extends Instrumentation {
    private Bundle args;
    private static final String TARGET="com.n2k02.pbar";
    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments); args=arguments; start();
    }
    private static void check(boolean ok,String reason){if(!ok)throw new AssertionError(reason);}
    @Override public void onStart(){
        Bundle result=new Bundle();
        try {
            Context target=getTargetContext();
            check(TARGET.equals(target.getPackageName()),"target package");
            check(!target.getPackageName().equals(getContext().getPackageName()),"separate probe");
            check(!target.getApplicationInfo().sourceDir.equals(getContext().getApplicationInfo().sourceDir),"separate APKs");
            check((target.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE)==0,"minified nondebuggable target");
            PackageInfo info=target.getPackageManager().getPackageInfo(TARGET,0);
            check(info.versionName.equals(args.getString("expectedVersionName")),"target version name");
            check(Long.toString(info.getLongVersionCode()).equals(args.getString("expectedVersionCode")),"target version code");
            ClassLoader loader=target.getClassLoader();
            Class<?> bridge=Class.forName(TARGET+".NativeApp",true,loader);
            check(bridge.getClassLoader()==loader,"target classloader");
            check(bridge.getField("AVAILABLE").getBoolean(null),"actual native library unavailable");
            verify(bridge);
            // The new updater depends on regular NetworkCore. Exercise the actual
            // target classloader's native planner rather than a Kotlin fallback.
            Class<?> core=Class.forName("dev.n2k02.networkcore.RustCore",true,loader);
            check(core.getClassLoader()==loader,"NetworkCore target classloader");
            Object singleton=core.getField("INSTANCE").get(null);
            check(Boolean.TRUE.equals(core.getMethod("getAvailable").invoke(singleton)),"NetworkCore native unavailable");
            long[] plan=(long[])core.getMethod("plan",long.class,int.class,long.class).invoke(null,11L,3,1L);
            check(java.util.Arrays.equals(plan,new long[]{0L,4L,4L,8L,8L,11L}),"NetworkCore actual native range planner");
            Log.i("N2K02-NativeSmoke","Verified transitive NetworkCore native planner");
            // Actual new updater JNI from the minified target APK, never the fixture.
            Class<?> scanner=Class.forName("dev.n2k02.updater.NativeMetadataScanner",true,loader);
            check(scanner.getClassLoader()==loader,"Updater target classloader");
            java.lang.reflect.Method scan=scanner.getDeclaredMethod("nativeScan",String.class,int.class,java.nio.ByteBuffer.class);
            scan.setAccessible(true);
            java.nio.ByteBuffer offsets=java.nio.ByteBuffer.allocateDirect(800).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            check(((Integer)scan.invoke(null,"{}",0,offsets))==0,"Rust updater object scan");
            String feed="[{},1,{\"x\":2}]";
            check(((Integer)scan.invoke(null,feed,1,offsets))==2
                && offsets.getInt(0)==1 && offsets.getInt(4)==3
                && feed.substring(offsets.getInt(8),offsets.getInt(12)).equals("{\"x\":2}"),
                "Rust updater array offsets");
            check(((Integer)scan.invoke(null,"[{}",1,offsets))==-1,"Rust updater malformed scan");
            Log.i("N2K02-NativeSmoke","Verified transitive Updater native metadata object/array/rejection");
            Log.i("N2K02-NativeSmoke","Native kernel loaded and validated");
            result.putString("stream","\nNATIVE_ASSERTIONS_PASSED\n");
            finish(Activity.RESULT_OK,result);
        } catch(Throwable failure){
            Log.e("N2K02-NativeSmoke","Native smoke failed",failure);
            result.putString("stream",Log.getStackTraceString(failure));
            finish(Activity.RESULT_CANCELED,result);
        }
    }
    private static void verify(Class<?> bridge) throws Exception {
        check(((Double)bridge.getMethod("etaUpdate",double.class,long.class,int.class).invoke(null,100.0,1000L,5))==130.0,"ETA smoothing");
        java.lang.reflect.Method session=bridge.getMethod("etaSessionAdd",long[].class,double.class,long.class,int.class);
        long[] state={-1,0,0,0,0,Double.doubleToRawLongBits(Double.NaN)};
        for(int p=0;p<=80;p++) check(((Integer)session.invoke(null,state,Double.NaN,p*1000L,p))==1,"native ETA session");
        check(state[0]==80&&state[4]==80&&Double.longBitsToDouble(state[5])==1000.0,"native ETA complete session");
        check(((Long)bridge.getMethod("etaSessionRemaining",long[].class,long.class,boolean.class).invoke(null,state,80500L,false))==19500L,"session query");
        check(((Double)bridge.getMethod("etaSessionObserved",long[].class).invoke(null,state))==1000.0,"session observed");
        check(((Integer)session.invoke(null,state,500.0,10L,0))==1&&state[0]==0&&state[4]==0&&Double.longBitsToDouble(state[5])==500.0,"ETA clock/restart");
        check(((Integer)session.invoke(null,new long[5],Double.NaN,0L,0))==-1,"ETA malformed snapshot");
        java.lang.reflect.Method rem=bridge.getMethod("etaRemaining",double.class,int.class,long.class);
        check(((Long)rem.invoke(null,200.0,40,500L))==11500L,"ETA remaining");
        check(((Double)bridge.getMethod("etaLearn",double.class,double.class).invoke(null,100.0,200.0))==140.0,"ETA learning");
        check(((Long)rem.invoke(null,1.0,101,0L))==-1L,"invalid percent");
        java.lang.reflect.Method guard=bridge.getMethod("etaRemaining",double.class,int.class,long.class);
        check(((Long)guard.invoke(null,100.0,50,-1L))==-1L,"malformed ETA time");
        java.lang.reflect.Method read=bridge.getMethod("readProgress",int.class,int.class,int.class,int.class,String[].class);
        check(((Integer)read.invoke(null,0,0,2,0,new String[]{"01%", "250%, 42 %"}))==42,"bounded native notification text parsing");
        check(((Integer)read.invoke(null,1,Integer.MAX_VALUE,2,0,new String[]{}))==100,"saturating structured progress");
        check(((Integer)read.invoke(null,0,0,32,0,new String[]{}))==-2,"malformed flags");
        check(((Integer)read.invoke(null,0,0,2,0,new String[]{new String(new char[4097])}))==-2,"oversize text");
        java.lang.reflect.Method timer=bridge.getMethod("parseTimer",String.class,long[].class);
        long[] time=new long[3];
        check(((Integer)timer.invoke(null,"RUNNING|⏳1:20|Σ2:00",time))==1 &&
            java.util.Arrays.equals(time,new long[]{80000,120000,33}),"native timer full parse");
        check(((Integer)timer.invoke(null,"RUNNING|⏳9223372036854775807|Σ5",time))==0,"native timer overflow rejected");
        check(((Integer)timer.invoke(null,"RUNNING|⏳1|Σ2",new long[2]))==-1,"native timer shape rejected");
        java.lang.reflect.Method tick=bridge.getMethod("planTimerTick",long.class,long.class,long.class,long.class,boolean.class);
        long dark=(Long)tick.invoke(null,20000L,5000L,20000L,18000L,false);
        check(dark>>>32==65 && (int)dark==-1,"native timer catches up without dark scheduling");
        java.lang.reflect.Method frame=bridge.getMethod("planFrame",int.class,long.class,long.class,int.class,long.class,long.class,long.class,long.class,long.class,long.class,float.class,float.class,long.class,int.class);
        long planned=(Long)frame.invoke(null,108,1000L,0L,0,0L,0L,0L,1000L,1000L,0L,1f,0f,0L,1080);
        check(Float.intBitsToFloat((int)(planned>>>32))==100f && (int)planned==-1,"native media endpoint stops redraws");
        planned=(Long)frame.invoke(null,98,1500L,0L,0,1000L,1000L,1000L,0L,0L,0L,1f,0f,0L,100);
        check(Float.intBitsToFloat((int)(planned>>>32))==50f && (int)planned==33,"native timer frame/pacing");
    }
}
