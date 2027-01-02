/* Copyright 2026 Gua

SPDX-License-Identifier: AGPL-3.0-only
Please see LICENSE files in the repository root for full details. */
(function () {
  const { rng, f1, vlin, glow, eglow, moonFace, mk, field, blit, fillAll, css, mix, sstep, lerp } = window.NAT;
  const HZ = 0.7, MX = 0.5, MY = 0.34, BOAT = 0.23;

  // Each streak is a few overlapping strands: [centre x, centre y, half length, half thickness, strength, y of the
  // strand it belongs to], x and length in widths, y and thickness in heights.
  const STREAKS = [
    [0.16, 0.2975, 0.36, 0.0056, 0.95], [0.46, 0.2962, 0.2, 0.0042, 0.75, 0.2975], [0.02, 0.3035, 0.17, 0.0046, 0.6, 0.2975],
    [0.4, 0.4375, 0.18, 0.0052, 0.85], [0.51, 0.441, 0.11, 0.004, 0.6, 0.4375],
    [0.88, 0.461, 0.28, 0.0066, 0.95], [0.68, 0.4588, 0.13, 0.0042, 0.6, 0.461], [0.97, 0.4672, 0.15, 0.0048, 0.6, 0.461],
    [0.28, 0.4905, 0.14, 0.0042, 0.6],
    [0.14, 0.5475, 0.25, 0.0054, 0.7], [0.36, 0.5495, 0.12, 0.0038, 0.5, 0.5475],
    [0.76, 0.5725, 0.17, 0.0042, 0.5],
    [0.2, 0.608, 0.19, 0.004, 0.5], [0.6, 0.6225, 0.2, 0.0034, 0.35],
  ];
  function cloudAt(x, y, flat = 1) {
    let clear = 1;
    for (let i = 0; i < STREAKS.length; i++) {
      const [cx, cy, L, H, s, mid = cy] = STREAKS[i], u = (x - cx) / L;
      if (Math.abs(u) >= 1) continue;
      const end = Math.sqrt(1 - Math.pow(Math.abs(u), 3.5)), sag = 0.0012 * f1(u * 1.6 + i * 3.7, 41 + i, 2);
      const puff = 0.8 + 0.55 * f1(u * L * 15 + i * 9.1, 61 + i, 2);
      const v = (y - mid) / flat + mid - cy - sag, t = v < 0 ? -v / (H * 1.75 * end * puff) : v / (H * 1.05 * end);
      clear *= 1 - s * Math.pow(1 - sstep(0, 1.25, t), 1.3) * sstep(0, 0.16, 1 - Math.abs(u));
    }
    return 1 - clear;
  }

  function boat(ctx, w, h, d) {
    const x = BOAT * w, y = HZ * h, s = 0.0395 * w;
    const sail = d ? '#0A1130' : '#4C6C7B', jib = d ? '#121B42' : '#6C8B98', hull = d ? '#050A1E' : '#34505E';
    // a short reflection, which the shader ripples
    ctx.save();
    ctx.beginPath(); ctx.rect(0, y, w, s); ctx.clip();
    eglow(ctx, x, y + 0.04 * s, 0.5 * s, 0.22 * s, hull, d ? 0.75 : 0.4);
    ctx.fillStyle = vlin(ctx, y, y + 0.75 * s, [[0, sail, d ? 0.5 : 0.3], [0.5, sail, d ? 0.2 : 0.13], [1, sail, 0]]);
    ctx.beginPath();
    ctx.moveTo(x - 0.36 * s, y);
    ctx.quadraticCurveTo(x - 0.2 * s, y + 0.5 * s, x, y + 0.75 * s);
    ctx.quadraticCurveTo(x + 0.2 * s, y + 0.4 * s, x + 0.3 * s, y);
    ctx.fill();
    ctx.restore();
    ctx.fillStyle = css(sail);
    ctx.beginPath();
    ctx.moveTo(x, y - s);
    ctx.quadraticCurveTo(x - 0.2 * s, y - 0.52 * s, x - 0.44 * s, y - 0.17 * s);
    ctx.quadraticCurveTo(x - 0.2 * s, y - 0.13 * s, x, y - 0.15 * s);
    ctx.fill();
    ctx.fillStyle = css(jib);
    ctx.beginPath();
    ctx.moveTo(x + 0.035 * s, y - 0.9 * s);
    ctx.quadraticCurveTo(x + 0.24 * s, y - 0.5 * s, x + 0.4 * s, y - 0.15 * s);
    ctx.quadraticCurveTo(x + 0.2 * s, y - 0.12 * s, x + 0.07 * s, y - 0.17 * s);
    ctx.quadraticCurveTo(x + 0.1 * s, y - 0.5 * s, x + 0.035 * s, y - 0.9 * s);
    ctx.fill();
    ctx.fillStyle = css(hull);
    ctx.beginPath();
    ctx.moveTo(x - 0.46 * s, y - 0.105 * s);
    ctx.quadraticCurveTo(x, y - 0.075 * s, x + 0.5 * s, y - 0.125 * s);
    ctx.quadraticCurveTo(x + 0.38 * s, y, x + 0.26 * s, y + 0.006 * s);
    ctx.lineTo(x - 0.36 * s, y + 0.006 * s);
    ctx.quadraticCurveTo(x - 0.44 * s, y - 0.03 * s, x - 0.46 * s, y - 0.105 * s);
    ctx.fill();
  }

  function plate(ctx, w, h, { dark: d }) {
    const mx = MX * w, my = MY * h, hy = HZ * h;
    fillAll(ctx, w, h, vlin(ctx, 0, hy, d
      ? [[0, '#050A1C'], [0.25, '#081028'], [0.5, '#0D1738'], [0.72, '#151F48'], [0.88, '#1E2958'], [1, '#2C3566']]
      : [[0, '#7DB3DF'], [0.25, '#9AC5E6'], [0.5, '#B9D7EC'], [0.72, '#CCE1EF'], [0.87, '#DCE8EF'], [0.95, '#EAEBE8'], [1, '#F5E5D2']]));
    if (d) {
      const r = rng(1907), u = w / 390;
      for (let i = 0; i < 520; i++) {
        const x = r(), t = r(), y = Math.pow(t, 1.25) * 0.6, big = r(), a = r(), warm = r();
        const away = sstep(0.1, 0.42, Math.hypot(x - MX, (y - MY) * 2796 / 1290));
        const seen = (1 - 0.9 * sstep(0.2, 0.6, y)) * (0.15 + 0.85 * away) * (1 - cloudAt(x, y));
        const alpha = (0.2 + 0.55 * a * a + 0.6 * sstep(0.86, 1, big)) * seen;
        const rad = (0.36 + 0.26 * big + 0.4 * sstep(0.93, 1, big) * seen * seen) * u * (0.75 + 0.25 * seen), col = warm > 0.82 ? '#FFF0DC' : warm < 0.35 ? '#C9D6FF' : '#EEF2FF';
        if (big > 0.955) glow(ctx, x * w, y * h, rad * 6, col, alpha * 0.28);
        ctx.fillStyle = css(col, alpha);
        ctx.beginPath(); ctx.arc(x * w, y * h, Math.max(rad, 0.5), 0, 6.2832); ctx.fill();
      }
      glow(ctx, mx, my, 0.68 * w, '#B8C6F0', 0.17);
      glow(ctx, mx, my, 0.23 * w, '#C6D0F2', 0.22);
      const R = 0.075 * w, c = mk(64, 64);
      ctx.fillStyle = '#F1EEE3';
      ctx.beginPath(); ctx.arc(mx, my, R, 0, 6.2832); ctx.fill();
      ctx.save();
      ctx.beginPath(); ctx.arc(mx, my, R * 0.98, 0, 6.2832); ctx.clip();
      fillAll(ctx, w, h, '#C4C8D6');
      // the face is drawn small and scaled up, which softens the seas
      moonFace(c.getContext('2d'), 32, 32, 30, '#F8F4E6', 1, -28, 0, 0.42);
      const k = R / 29.4;
      ctx.imageSmoothingQuality = 'high';
      ctx.drawImage(c, mx - 32 * k, my - 32 * k, 64 * k, 64 * k);
      ctx.restore();
    } else {
      glow(ctx, mx, my, 1.0 * w, '#FFF9EE', 0.42);
      glow(ctx, mx, my, 0.34 * w, '#FFF3D6', 0.6);
      glow(ctx, mx, my, 0.11 * w, '#FFFDF4', 0.6);
      ctx.fillStyle = '#FFFEF8';
      ctx.beginPath(); ctx.arc(mx, my, 0.045 * w, 0, 6.2832); ctx.fill();
    }
    // streaks catch the light near the disc and sink into the haze away from it
    const y0 = 0.28, y1 = 0.64, near = d ? [176, 188, 232] : [255, 253, 246], far = d ? [92, 106, 164] : [255, 255, 255];
    blit(ctx, field(w, (y1 - y0) * h, 520, (x, v, out) => {
      const y = lerp(y0, y1, v), a = cloudAt(x, y, d ? 1 : 0.66), k = Math.exp(-Math.pow(Math.hypot(x - MX, (y - MY) * 2.167) / 0.3, 2));
      for (let c = 0; c < 3; c++) out[c] = lerp(far[c], near[c], k);
      out[3] = 255 * a * (d ? 0.3 + 0.16 * k : 0.465 + 0.075 * k) * (1 - 0.35 * sstep(0.5, 0.64, y));
    }), 0, y0 * h, w, (y1 - y0) * h);

    ctx.fillStyle = vlin(ctx, hy, h, d
      ? [[0, '#232D5C'], [0.12, '#1B2550'], [0.4, '#121A3E'], [0.7, '#0C1330'], [1, '#080E26']]
      : [[0, '#B2D6DE'], [0.12, '#A3CDD8'], [0.4, '#89BDCC'], [0.7, '#70ABC0'], [1, '#5E9DB6']]);
    ctx.fillRect(0, hy, w, h - hy);
    eglow(ctx, mx, hy, 0.62 * w, 0.022 * h, d ? '#8E9DDA' : '#FFFFFF', d ? 0.34 : 0.55);
    boat(ctx, w, h, d);
  }

  // Every speed below is a whole number of turns or cells in 1800 s, so the clock can wrap without a jump.
  const frag = `
float ihm(float x){return x-1019.0*floor((x+0.5)*(1.0/1019.0));}
float icube(float n){return ihm(ihm(n*n)*n);}
float ih(vec2 c,float s){return icube(ihm(icube(ihm(c.x*19.0+c.y*56.0+s*211.0+101.0))+c.x*233.0+s*331.0+13.0));}
float turn(float k){return 6.2831853*fract(u_time*k/1800.0);}
float swellAt(float i,float j,float s,float slow){
  float h=ih(vec2(ihm(i),j),s);
  float k=floor((130.0+h-131.0*floor(h/131.0))*slow);
  return 0.5+0.5*sin(6.2831853*fract(h/1019.0+u_time*k/1800.0));
}
float waveRow(float j,float n,float x,float wide,float s,float slow){
  float c=j-n*floor(j/n);
  float q=x/wide+ih(vec2(c,7.0),s+3.0)/97.0;
  float i=floor(q);
  float f=q-i;
  return mix(swellAt(i,c,s,slow),swellAt(i+1.0,c,s,slow),f*f*(3.0-2.0*f));
}
float rowSize(float v){return 0.0019*exp(0.013*v);}
float waves(float x,float v,float scale,float n,float aspect,float s,float slow){
  float move=n*u_time/1800.0;
  float r=v/scale-move;
  float j=floor(r);
  float f=r-j;
  float a=waveRow(j,n,x,aspect*scale*rowSize((j+move)*scale),s,slow);
  float b=waveRow(j+1.0,n,x,aspect*scale*rowSize((j+1.0+move)*scale),s,slow);
  return mix(a,b,f*f*(3.0-2.0*f))-0.28*(1.0-sq(2.0*f-1.0));
}
void main(){
  vec2 p=gl_FragCoord.xy/u_res;
  float asp=u_res.x/u_res.y;
  float hz=0.3;
  float px=1.0/u_res.y;
  vec2 lean=vec2(4.0*p.x*(1.0-p.x),1.0);
  vec3 col;
  if(p.y>hz){
    float up=p.y-hz;
    vec2 s=p-u_tilt*lean*vec2(0.0035/asp,0.0035)*vec2(1.0,smoothstep(0.06,0.2,up)*(1.0-smoothstep(0.58,0.7,up)));
    float bx=(s.x-0.23)*asp;
    float win=(1.0-smoothstep(0.017,0.03,abs(bx)))*(1.0-smoothstep(0.026,0.042,up));
    float roll=0.045*sin(turn(283.0))+0.025*sin(turn(419.0)+1.3);
    s.x-=roll*up*win/asp;
    s.y-=(0.0005*sin(turn(347.0)+0.6))*win*smoothstep(0.0,0.0025,up);
    col=plate(s);
    vec2 g=vec2(s.x*5.0,(s.y-0.52)*5.0/asp);
    vec2 c=floor(g);
    float hs=ih(c,31.0);
    float dice=ih(c,37.0);
    vec2 at=c+vec2(0.16+0.68*fract(hs/37.0),0.16+0.68*fract(hs/5.3));
    float dist=length(g-at)*asp/5.0;
    float core=max(0.00085,0.75*px);
    float tw=0.5+0.5*sin(turn(150.0+floor(dice*0.22))+hs);
    float star=exp(-sq(dist/core))+0.16*exp(-sq(dist/(core*3.6)));
    float clear=smoothstep(0.12,0.26,length(vec2((s.x-0.5)*asp,s.y-0.66)))*smoothstep(0.5,0.62,s.y);
    col+=u_dark*vec3(0.86,0.91,1.0)*star*clear*step(dice,430.0)*(0.2+0.7*tw*tw);
  }else{
    float d=hz-p.y;
    float depth=d/hz;
    float x=(p.x-0.5)*asp-u_tilt.x*(0.0035+0.0025*depth);
    float v=log(1.0+d*6.84)/0.013;
    float size=rowSize(v);
    float sharp=smoothstep(0.4,1.9,size*u_res.y);

    vec2 o=sendAt(asp);
    vec2 ro=vec2(p.x*asp-o.x,(p.y-o.y)*2.7);
    float rad=length(ro);
    float rise=smoothstep(0.0,0.14,1.0-u_pulse);
    float edge=(rad-ringR(asp))/(0.011+0.034*(1.0-u_pulse));
    float ring=u_pulse*rise*exp(-edge*edge)*smoothstep(0.0,0.05,d);

    float swell=waves(x,v,9.0,30.0,11.0,11.0,0.45);
    float big=waves(x,v,1.15,225.0,6.6,23.0,0.75);
    float fine=waves(x,v,0.8,300.0,6.2,47.0,0.9);
    float w=0.62*big+0.38*fine+0.13*(swell-0.5)+0.26*ring;
    w=mix(0.37,w,sharp*mix(0.45,1.0,smoothstep(0.0,0.3,depth)));

    vec2 s=p;
    s.x-=u_tilt.x*lean.x*0.0035/asp;
    s.x+=(0.012*(fine-0.5)+0.008*(big-0.5))*smoothstep(0.0,0.02,d)*asp;
    col=plate(clamp(s,0.0,1.0));

    col*=1.0+(swell-0.5)*mix(0.05,0.12,u_dark)*smoothstep(0.0,0.1,d);
    vec3 sheen=mix(vec3(0.86,0.95,0.97),vec3(0.42,0.50,0.80),u_dark);
    float ripple=smoothstep(0.57,0.9,w)*smoothstep(0.0,0.06,d);
    col=mix(col,sheen,ripple*mix(0.16,0.10,u_dark));

    float reach=asp*(0.015+0.095*pow(depth,0.9));
    float q=x/reach;
    float lift=0.16*rise*sendGlow(vec2(0.5*asp,p.y),vec2(0.5*asp,0.12),asp);
    float t=mix(0.06,0.32,pow(smoothstep(0.0,0.45,depth),0.7))+0.13*q*q-0.4*lift;
    float soft=smoothstep(t-0.06,t+0.10,w);
    float core=smoothstep(t+0.08,t+0.26,w);
    float glowing=exp(-0.28*q*q);
    vec3 pale=mix(vec3(0.93,0.98,0.99),vec3(0.66,0.73,0.95),u_dark);
    vec3 warm=mix(vec3(1.0,0.995,0.965),mix(vec3(0.97,0.955,0.90),vec3(0.82,0.87,1.0),smoothstep(0.0,0.7,depth)),u_dark);
    float fade=mix(1.0,0.68,depth);
    vec3 haze=mix(pale,vec3(0.48,0.57,0.93),u_dark);
    col=mix(col,haze,(0.12+0.14*(1.0-depth)+lift)*glowing);
    col=mix(col,pale,soft*fade*mix(0.5,0.42,u_dark));
    col=mix(col,warm,core*fade*mix(0.75,0.68+0.2*sq(1.0-depth),u_dark));
    col=mix(col,sheen,ring*mix(0.28,0.24,u_dark));
  }
  gl_FragColor=vec4(dither(col),1.0);
}`;

  (window.GUA_ART = window.GUA_ART || []).push({ id: 'moon-tide', stillTime: 31, plate, frag });
})();
