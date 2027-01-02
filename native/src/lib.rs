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
        // Whitespace cannot begin another ASCII digit run.
        i = end;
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
    #[test]fn failed_candidate_skips_only_whitespace(){
        for (input, expected) in [
            ("12    34%",34),("12\t\n\r7%",7),("12    x9%",9),
            ("100  250%  2%",2),("1    ",-1),("1\u{a0}2%",2),
            ("12    %",12),("0  0%",0),("000    42%",42)
        ] {
            assert_eq!(text_percent(&input.encode_utf16().collect::<Vec<_>>()),expected);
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

// Packed frame progress and next delay preserve the original interpolation and
// visible-pixel pacing. All scene inputs are primitive; no allocation or state retained.
fn frame_elapsed(now:i64,anchor:i64)->i64{now.saturating_sub(anchor).max(0)}
#[allow(clippy::too_many_arguments)]
fn frame_plan(flags:i32,now:i64,demo_started:i64,progress:i32,timer_remaining:i64,timer_duration:i64,timer_anchor:i64,
 media_position:i64,media_duration:i64,media_anchor:i64,speed:f32,correction:f32,correction_anchor:i64,pixels:i32)->i64 {
    if !(0..=1023).contains(&flags) || flags >> 7 == 7{return -1;}
    let (demo,timer,media,playing,indeterminate,signal,animation)=(flags&1!=0,flags&2!=0,flags&4!=0,flags&8!=0,flags&16!=0,flags&32!=0,flags&64!=0);
    let speed=if speed.is_finite(){speed.clamp(-4.,4.)}else{1.};let correction=if correction.is_finite(){correction}else{0.};
    let display=if demo {(frame_elapsed(now,demo_started) as f32*100./10000.).clamp(0.,100.)}
        else if timer&&timer_duration>0&&timer_anchor>0 {let left=(timer_remaining.max(0)-frame_elapsed(now,timer_anchor)).clamp(0,timer_duration);100.*(timer_duration-left)as f32/timer_duration as f32}
        else if media&&media_duration>0 {let elapsed=if playing{frame_elapsed(now,media_anchor)}else{0};let raw=media_position.max(0)as f32+elapsed as f32*speed;let remaining=if playing{correction*(1.-frame_elapsed(now,correction_anchor)as f32/650.).clamp(0.,1.)}else{0.};(raw+remaining).clamp(0.,media_duration as f32)*100./media_duration as f32}
        else {progress.clamp(0,100)as f32};
    let mut delay=-1i32;
    if animation&&(demo||(signal&&(indeterminate||(media&&playing&&media_duration>0)||(timer&&timer_duration>0)))){
        let correcting=media&&playing&&correction!=0.&&frame_elapsed(now,correction_anchor)<650;
        if demo||indeterminate||correcting {delay=33;}
        else {let advancing=media&&playing&&((speed>0.&&display<100.)||(speed<0.&&display>0.));
            let duration=if advancing&&media_duration>0&&speed.abs()>0.001{media_duration as f64/speed.abs()as f64}else if timer&&display<100.&&timer_duration>0{timer_duration as f64}else{0.};
            if duration>0.{delay=((duration/pixels.max(1)as f64)as i64).clamp(33,1000)as i32;}
        }
    }
    // Android thermal status is delivered by callback, never polled per draw.
    // Only slow scheduled frames. A sleeping or completed bar must stay idle.
    if delay > 0 {
        delay = delay.max(match flags >> 7 {
            2 => 66,       // moderate
            3 => 125,      // severe
            4..=6 => 500,  // critical through shutdown
            _ => 33,
        });
    }
    ((display.to_bits() as u64)<<32|delay as u32 as u64)as i64
}
#[allow(clippy::too_many_arguments)]
#[unsafe(no_mangle)]pub extern "C" fn overlay_frame_plan(flags:i32,now:i64,demo_started:i64,progress:i32,timer_remaining:i64,timer_duration:i64,timer_anchor:i64,
 media_position:i64,media_duration:i64,media_anchor:i64,speed:f32,correction:f32,correction_anchor:i64,pixels:i32)->i64 {
    frame_plan(flags,now,demo_started,progress,timer_remaining,timer_duration,timer_anchor,media_position,media_duration,media_anchor,speed,correction,correction_anchor,pixels)
}
#[cfg(test)]mod frame_tests{
use super::*;
fn values(p:i64)->(f32,i32){(f32::from_bits((p as u64>>32)as u32),p as i32)}
#[test]fn endpoints_and_screen_gates(){let f=4|8|32|64;assert_eq!(values(frame_plan(f,1000,0,0,0,0,0,1000,1000,0,1.,0.,0,1080)),(100.,-1));assert_eq!(values(frame_plan(f,1000,0,0,0,0,0,0,1000,0,-1.,0.,0,1080)),(0.,-1));assert_eq!(values(frame_plan(f&!64,0,0,0,0,0,0,0,1000,0,1.,0.,0,100)),(0.,-1));}
#[test]
fn thermal_limits_preserve_progress_idle_and_slow_frames() {
    for (status, expected) in [33,33,66,125,500,500,500].into_iter().enumerate() {
        let frame = |enabled, pixels| values(frame_plan(
            ((status as i32) << 7) | 2 | 32 | enabled, 1500, 0, 0,
            1000, 1000, 1000, 0, 0, 0, 1., 0., 0, pixels));
        assert_eq!(frame(64,100), (50.,expected));
        assert_eq!(frame(0,100), (50.,-1));
        assert_eq!(frame(64,1), (50.,1000));
    }
    assert_eq!(frame_plan(7<<7,0,0,0,0,0,0,0,0,0,0.,0.,0,1), -1);
}
#[test]fn timers_and_correction(){assert_eq!(values(frame_plan(2|32|64,1500,0,0,1000,1000,1000,0,0,0,1.,0.,0,100)),(50.,33));assert_eq!(values(frame_plan(4|8|32|64,1325,0,0,0,0,0,1000,2000,1000,1.,100.,1000,100)),(68.75,33));assert_eq!(frame_plan(1024,0,0,0,0,0,0,0,0,0,0.,0.,0,1),-1);}
}

// Bounded UTF-16 Clock sort-key parser: single scan, no token/string allocations.
// Uncommon Unicode number/space representations defer to Kotlin's exact legacy parsing.
fn clock_value(mut text: &[u16]) -> Result<i64,i32> {
    if text.iter().any(|&c| c > 127) { return Err(-1); }
    while text.first().is_some_and(|&c| matches!(c,9..=13|28..=32)) { text = &text[1..]; }
    while text.last().is_some_and(|&c| matches!(c,9..=13|28..=32)) { text = &text[..text.len()-1]; }
    let mut value=0i64;
    let mut fields=0;
    for part in text.split(|&c| c==58) {
        fields+=1;
        if fields>3||part.is_empty(){return Err(0);}
        let (negative, digits)=match part[0] {45=>(true,&part[1..]),43=>(false,&part[1..]),_=>(false,part)};
        if digits.is_empty(){return Err(0);}
        let mut component=0i64;
        for &digit in digits {
            if !(48..=57).contains(&digit){return Err(0);}
            component=component.checked_mul(10).and_then(|v| v.checked_sub(i64::from(digit-48))).ok_or(0)?;
        }
        if !negative {component=component.checked_neg().ok_or(0)?;}
        value=value.checked_mul(60).and_then(|v|v.checked_add(component)).ok_or(0)?;
    }
    value.checked_mul(1000).ok_or(0)
}
// Both callers guarantee 0 <= elapsed <= total and total > 0.
// Ordinary durations need only a machine-width division. Retain exact wide
// arithmetic when the numerator would overflow (including extreme clocks).
fn exact_timer_percent(elapsed:i64,total:i64)->i64 {
    match elapsed.checked_mul(100) {
        Some(numerator)=>numerator/total,
        None=>(i128::from(elapsed)*100/i128::from(total)) as i64,
    }
}
fn timer_key(text: &[u16]) -> Result<[i64;3],i32> {
    if text.len()>4096{return Err(0);}
    if !text.windows(7).any(|w|w==[82,85,78,78,73,78,71]){return Err(0);}
    let (mut remaining,mut total)=(None,None);
    for field in text.split(|&c|c==124) {
        if remaining.is_none() {
            if let Some(i)=field.iter().position(|&c|c==0x23f3){remaining=Some(clock_value(&field[i+1..])?);}
        }
        if total.is_none() {
            if let Some(i)=field.iter().position(|&c|c==0x03a3){total=Some(clock_value(&field[i+1..])?);}
        }
        if remaining.is_some()&&total.is_some(){break;}
    }
    let remaining=remaining.ok_or(0)?;let total=total.ok_or(0)?;
    if remaining<0||total<=0{return Err(0);}
    let elapsed=total-remaining.min(total);
    let percent=exact_timer_percent(elapsed,total);
    Ok([remaining,total,percent])
}
// SAFETY: JNI validates lengths and provides distinct fixed stack arrays.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn parse_timer_key(text:*const u16,n:usize,out:*mut i64,m:usize)->i32{
    if text.is_null()||out.is_null()||n>4096||m!=3{return -1;}
    match timer_key(unsafe{core::slice::from_raw_parts(text,n)}){
        Ok(result)=>{unsafe{core::slice::from_raw_parts_mut(out,m)}.copy_from_slice(&result);1},
        Err(status)=>status,
    }
}
#[cfg(test)]mod timer_key_tests{
    use super::*;
    fn parse(s:&str)->Result<[i64;3],i32>{timer_key(&s.encode_utf16().collect::<Vec<_>>())}
    #[test]fn timing_and_first_marker(){
        assert_eq!(parse("RUNNING|⏳1:20|Σ2:00"),Ok([80000,120000,33]));
        assert_eq!(parse("x|RUNNING|Σ2:01:00|⏳1:01:00|⏳0"),Ok([3660000,7260000,49]));
        assert_eq!(parse("RUNNING|⏳10|Σ5"),Ok([10000,5000,0]));
        assert_eq!(parse("RUNNING|⏳0|Σ5"),Ok([0,5000,100]));
    }
    #[test]fn malformed_no_wrap(){
        for bad in ["RUNNING|⏳9223372036854775807|Σ2","RUNNING|⏳0|Σ0","RUNNING|⏳1:-99|Σ5","RUNNING|⏳x|⏳1|Σ5","STOPPED|⏳1|Σ5","RUNNING|⏳1:2:3:4|Σ5"]{assert_eq!(parse(bad),Err(0),"{bad}");}
        assert_eq!(parse("RUNNING|⏳١|Σ5"),Err(-1));
        assert_eq!(parse("RUNNING|⏳0|Σ9223372036854775"),Ok([0,9223372036854775000,100]));
        assert_eq!(parse(&"x".repeat(4097)),Err(0));
    }
}

// Same packed representation as the frame planner's delay, with an exact integer percent.
#[unsafe(no_mangle)]
pub extern "C" fn timer_tick_plan(remaining:i64,anchor:i64,total:i64,now:i64,interactive:i32)->i64{
    if !(0..=1).contains(&interactive){return -1;}
    let remaining=(remaining.max(0)-frame_elapsed(now,anchor)).max(0);
    let elapsed=if total>0{total-remaining.min(total)}else{0};
    let percent=if total>0{exact_timer_percent(elapsed,total) as i32}else{0};
    let delay=if interactive==1&&remaining>0&&total>0{
        let next=total as f64*f64::from(percent.min(99)+1)/100.;
        ((next-elapsed as f64)as i64).clamp(1000,30000) as i32
    }else{-1};
    ((percent as u64)<<32|delay as u32 as u64)as i64
}
#[cfg(test)]mod timer_tick_tests{
    use super::*;
    #[test]fn ordinary_and_extreme_percent_match_wide_reference(){
        for total in [1,59,60,999,1000,60000,86400000,i64::MAX/100-1,i64::MAX/100,i64::MAX/100+1,i64::MAX-1,i64::MAX] {
            for p in 0..=100 {
                let edge=(i128::from(total)*p/100) as i64;
                for elapsed in [edge.saturating_sub(1).max(0),edge,edge.saturating_add(1).min(total)] {
                    let expected=(i128::from(elapsed)*100/i128::from(total)) as i64;
                    assert_eq!(exact_timer_percent(elapsed,total),expected);
                    let plan=timer_tick_plan(total-elapsed,0,total,0,0);
                    assert_eq!((plan>>32,plan as i32),(expected,-1));
                }
            }
        }
        let mut seed=19u64;
        for _ in 0..4096 {
            seed=seed.wrapping_mul(6364136223846793005).wrapping_add(1);
            let total=((seed>>1) as i64).max(1);
            seed=seed.wrapping_mul(6364136223846793005).wrapping_add(1);
            let elapsed=((seed>>1) as i64)%total;
            assert_eq!(exact_timer_percent(elapsed,total),(i128::from(elapsed)*100/i128::from(total)) as i64);
        }
    }
    #[test]fn active_dark_and_finished(){
        let plan=timer_tick_plan(20000,5000,20000,18000,1);
        assert_eq!((plan>>32,plan as i32),(65,1000));
        let plan=timer_tick_plan(20000,5000,20000,18000,0);
        assert_eq!((plan>>32,plan as i32),(65,-1));
        let plan=timer_tick_plan(20000,5000,20000,30000,1);
        assert_eq!((plan>>32,plan as i32),(100,-1));
        assert_eq!(timer_tick_plan(i64::MAX,i64::MIN,i64::MAX,i64::MAX,1)>>32,100);
    }
}

// The caller owns six primitive words: no native handle, allocation, or lifetime race.
// Each transition validates the entire snapshot before committing a replacement.
fn eta_session(state: &mut [i64; 6], learned: f64, now: i64, percent: i32) -> Option<()> {
    let [last, at, first, first_at, steps, bits] = *state;
    let speed = f64::from_bits(bits as u64);
    if !(-1..=100).contains(&last) || !(0..=100).contains(&first) || at < 0 ||
        first_at < 0 || first_at > at || !(0..=100).contains(&steps) ||
        (!speed.is_nan() && (!speed.is_finite() || speed <= 0.0)) ||
        (!learned.is_nan() && (!learned.is_finite() || learned <= 0.0)) { return None; }
    if !(0..=100).contains(&percent) || now < 0 { return Some(()); }
    let p = i64::from(percent);
    if last < 0 || p < last || now < at {
        *state = [p, now, p, now, 0, learned.to_bits() as i64];
    } else if p > last && now > at {
        let next = update(if speed.is_nan() { -1.0 } else { speed }, now-at, (p-last) as i32)?;
        *state = [p, now, first, first_at, steps.checked_add(1)?, next.to_bits() as i64];
    }
    Some(())
}

/// SAFETY: JNI supplies exactly six aligned initialized writable i64 words.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn eta_session_add(state: *mut i64, learned: f64, now: i64, percent: i32) -> i32 {
    if state.is_null() {return -1;}
    let state = unsafe { &mut *state.cast::<[i64;6]>() };
    if eta_session(state, learned, now, percent).is_some() {1} else {-1}
}

#[cfg(test)]
mod eta_session_tests {
    use super::*;
    #[test] fn state_reset_seed_duplicate_and_malformed() {
        let nan=f64::NAN;
        let mut s=[-1,0,0,0,0,nan.to_bits() as i64];
        for p in 0..=80 { assert_eq!(eta_session(&mut s,nan,p as i64*1000,p),Some(())); }
        assert_eq!(s[0..5],[80,80000,0,0,80]);
        assert_eq!(f64::from_bits(s[5] as u64),1000.0);
        let copy=s; eta_session(&mut s,nan,81000,80); assert_eq!(copy,s);
        eta_session(&mut s,nan,81000,101); assert_eq!(copy,s);
        eta_session(&mut s,500.0,100,0); assert_eq!(s,[0,100,0,100,0,500.0f64.to_bits() as i64]);
        s[3]=101; let copy=s; assert_eq!(eta_session(&mut s,nan,200,1),None); assert_eq!(copy,s);
    }
}

// Complete ETA query (including confidence and clock), and completion-learning
// evidence from the same native session snapshot.
fn session_remaining(state:&[i64;6], now:i64, seeded: bool)->Option<i64>{
    let [last,at,_,_,steps,bits]=*state;
    if at<0 || now<at || !(0..=100).contains(&last) || !(0..=100).contains(&steps) || (!seeded&&steps<3){return None}
    remaining(f64::from_bits(bits as u64),last as i32,now-at)
}
fn session_observed(state:&[i64;6])->Option<f64>{
    let [last,at,first,first_at,steps,_]=*state;
    if !(0..=100).contains(&last)||!(0..=100).contains(&first)||first_at<0||at<=first_at||steps<3||steps>100||last-first<50{return None}
    Some((at-first_at) as f64/(last-first) as f64)
}
/// SAFETY: JNI supplies six aligned initialized readable i64 words.
#[unsafe(no_mangle)]pub unsafe extern "C" fn eta_session_remaining(state:*const i64, now:i64,seeded:i32)->i64{
    if state.is_null()||!(0..=1).contains(&seeded){return -2}
    session_remaining(unsafe{&*state.cast::<[i64;6]>()},now,seeded==1).unwrap_or(-1)
}
/// SAFETY: JNI supplies six aligned initialized readable i64 words.
#[unsafe(no_mangle)]pub unsafe extern "C" fn eta_session_observed(state:*const i64)->f64{
    if state.is_null(){return -1.0}
    session_observed(unsafe{&*state.cast::<[i64;6]>()}).unwrap_or(f64::NAN)
}
#[cfg(test)]mod eta_query_tests{
    use super::*;
    #[test]fn evidence(){
        let state=[80,80000,0,0,80,1000.0f64.to_bits() as i64];
        assert_eq!(session_remaining(&state,80500,false),Some(19500));
        assert_eq!(session_remaining(&state,900000,false),Some(1000));
        assert_eq!(session_remaining(&state,100,false),None);
        assert_eq!(session_observed(&state),Some(1000.0));
        let mut state=state;state[4]=2;
        assert_eq!(session_remaining(&state,80000,false),None);
        assert_eq!(session_remaining(&state,80000,true),Some(20000));
        assert_eq!(session_observed(&state),None);
    }
}
