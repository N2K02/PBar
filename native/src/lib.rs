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

// Java's default regex \d and \s are ASCII. Preserve the first valid full digit run;
// ignore leading zeroes and digits inside larger numbers (e.g. 250%).
fn ascii_digit(c: u16) -> bool { (48..=57).contains(&c) }
fn ascii_space(c: u16) -> bool { c == 32 || (9..=13).contains(&c) }
fn text_percent(text: &[u16]) -> i32 {
    let mut i = 0usize;
    while i < text.len() {
        if !ascii_digit(text[i]) { i += 1; continue; }
        let begin = i;
        let mut number = 0i32;
        while i < text.len() && ascii_digit(text[i]) {
            if i - begin < 3 { number = number * 10 + i32::from(text[i] - 48); }
            i += 1;
        }
        let digits = i - begin;
        if digits > 3 || (digits == 3 && number != 100) || (digits > 1 && text[begin] == 48) { continue; }
        let mut end = i;
        while end < text.len() && ascii_space(text[end]) { end += 1; }
        if end < text.len() && text[end] == 37 { return number; }
    }
    -1
}
// Returns -2 malformed, -1 absent, 101 indeterminate, 0..100 definite.
fn notification_progress(max: i32, progress: i32, flags: i32, timer_percent: i32, text: i32) -> i32 {
    if !(0..=31).contains(&flags) || !(-1..=100).contains(&text) { return -2; }
    if flags & 8 != 0 { return if flags & 16 != 0 { timer_percent.clamp(0,100) } else {101}; }
    if flags & 1 != 0 { return 101; }
    let ongoing = flags & 2 != 0;
    let value = if max > 0 { (i64::from(progress)*100 / i64::from(max)).clamp(0,100) as i32 }
        else if text >= 0 && (ongoing || flags & 4 != 0) { text } else { return -1; };
    if value == 100 && !ongoing { -1 } else { value }
}
// SAFETY: C validates count and supplies a non-null bounded UTF-16 stack slice, no Java objects retained.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn notification_text_percent(text: *const u16, n: usize) -> i32 {
    if text.is_null() || n > 4096 { return -2; }
    text_percent(unsafe {core::slice::from_raw_parts(text,n)})
}
#[unsafe(no_mangle)]
pub extern "C" fn notification_read_progress(max:i32, progress:i32, flags:i32, timer_percent:i32, text:i32) -> i32 {
    notification_progress(max,progress,flags,timer_percent,text)
}
#[cfg(test)]mod notification_tests {
    use super::*;
    #[test]fn text_boundaries(){
        for (text,expected) in [("42% of 1.2 GB",42),("100 %",100),("250%, 7%",7),("01%",-1),("0%",0),("9\t%",9),("5\u{a0}%",-1),("😀10%",10),("12345678901%",-1),("٢٠%",-1)] {
            assert_eq!(text_percent(&text.encode_utf16().collect::<Vec<_>>()),expected,"{}",text);
        }
    }
    #[test]fn numeric_saturation_and_precedence(){
        assert_eq!(notification_progress(1,i32::MAX,2,0,-1),100);
        assert_eq!(notification_progress(1,i32::MIN,2,0,-1),0);
        assert_eq!(notification_progress(1,i32::MAX,0,0,-1),-1);
        assert_eq!(notification_progress(10,1,1,0,90),101);
        assert_eq!(notification_progress(10,1,8,0,90),101);
        assert_eq!(notification_progress(10,1,24,80,90),80);
        assert_eq!(notification_progress(0,0,4,0,42),42);
        assert_eq!(notification_progress(0,0,0,0,42),-1);
        assert_eq!(notification_progress(0,0,32,0,42),-2);
    }
}
