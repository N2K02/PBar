#![cfg_attr(not(test), no_std)]
// No runtime, allocator, or third-party dependencies are needed by this bounded kernel.
#[cfg(not(test))]
unsafe extern "C" { fn abort() -> !; }
#[cfg(not(test))]
#[panic_handler]
fn panic(_: &core::panic::PanicInfo<'_>) -> ! { unsafe { abort() } }

fn update(old:f64,elapsed:i64,delta:i32)->Option<f64>{
 if elapsed<=0||delta<=0||delta>100||!old.is_finite()||old==0.0{return None}
 let step=elapsed as f64/delta as f64;
 Some(if old<0.0{step}else{old*0.7+step*0.3})
}
fn remaining(speed:f64,percent:i32,elapsed:i64)->Option<i64>{
 if !speed.is_finite()||speed<=0.0||elapsed<0||!(0..=100).contains(&percent){return None}
 let left=speed*(100-percent) as f64-elapsed as f64;
 Some(left.max(if percent>=100{0.0}else{speed}) as i64)
}
fn learned(previous:f64,observed:f64)->f64{if !observed.is_finite()||observed<=0.0{return if previous.is_finite()&&previous>0.0{previous}else{f64::NAN}}if previous<=0.0||!previous.is_finite(){observed}else{previous*0.6+observed*0.4}}
#[unsafe(no_mangle)]pub extern "C" fn eta_update(old:f64,elapsed:i64,delta:i32)->f64{update(old,elapsed,delta).unwrap_or(f64::NAN)}
#[unsafe(no_mangle)]pub extern "C" fn eta_remaining(speed:f64,p:i32,e:i64)->i64{remaining(speed,p,e).unwrap_or(-1)}
#[unsafe(no_mangle)]pub extern "C" fn eta_learn(previous:f64,observed:f64)->f64{learned(previous,observed)}
#[cfg(test)]mod tests{use super::*;
#[test]fn updates(){assert_eq!(update(-1.0,1000,5),Some(200.0));assert_eq!(update(100.0,1000,5),Some(130.0));assert_eq!(remaining(200.0,40,500),Some(11500));assert_eq!(remaining(200.0,40,15000),Some(200));assert_eq!(remaining(200.0,100,5),Some(0));assert_eq!(learned(f64::NAN,200.0),200.0);assert_eq!(learned(100.0,200.0),140.0);}
#[test]fn invalid(){assert!(update(f64::NAN,10,1).is_none());assert!(update(1.0,0,1).is_none());assert!(remaining(-1.0,50,0).is_none());assert!(remaining(1.0,101,0).is_none());assert!(remaining(1.0,50,-1).is_none());assert!(update(-1.0,1000,101).is_none());assert_eq!(learned(100.0,f64::NAN),100.0);}
}
