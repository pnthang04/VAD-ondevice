export function draw(canvas, frames, result, start, end, live) {
  const {clientWidth: width, clientHeight: height} = canvas;
  const density = Math.min(devicePixelRatio || 1, 2);
  if (canvas.width !== Math.round(width * density) || canvas.height !== Math.round(height * density)) {
    canvas.width = Math.round(width * density);
    canvas.height = Math.round(height * density);
  }
  const ctx = canvas.getContext('2d');
  ctx.setTransform(density, 0, 0, density, 0, 0);
  ctx.clearRect(0, 0, width, height);
  const left = 32;
  const right = width - 14;
  const top = 16;
  const bottom = height - 26;
  const span = live ? 8 : Math.max(.032, result.duration);
  const first = live ? Math.max(0, result.duration - span) : 0;
  const x = t => left + (right - left) * (t - first) / span;
  const y = p => bottom - (bottom - top) * p;
  ctx.font = '11px system-ui';
  ctx.fillStyle = '#a8c8bc';
  for (let i = 0; i <= 4; i++) {
    const p = i / 4;
    ctx.fillText(String(100 * p), 6, y(p) + 4);
    ctx.strokeStyle = '#294d42';
    ctx.beginPath();
    ctx.moveTo(left, y(p));
    ctx.lineTo(right, y(p));
    ctx.stroke();
    ctx.textAlign = i === 0 ? 'left' : i === 4 ? 'right' : 'center';
    ctx.fillText((first + span * p).toFixed(1) + 's', x(first + span * p), height - 8);
    ctx.textAlign = 'left';
  }
  ctx.save();
  ctx.beginPath();
  ctx.rect(left, top, right - left, bottom - top);
  ctx.clip();
  ctx.fillStyle = '#1d5747';
  for (const [a, b] of result.segments) {
    if (b > first) ctx.fillRect(x(a), top, x(b) - x(a), bottom - top);
  }
  const step = Math.max(1, Math.floor(span / .032 / Math.max(1, right - left)));
  const offset = Math.floor(first / .032);
  ctx.beginPath();
  for (let i = offset; i < frames.length; i += step) {
    let min = 0;
    let max = 0;
    for (let j = i; j < Math.min(i + step, frames.length); j++) {
      min = Math.min(min, frames[j].min);
      max = Math.max(max, frames[j].max);
    }
    const cx = x(i * .032);
    ctx.moveTo(cx, y(.5 + min * .5));
    ctx.lineTo(cx, y(.5 + max * .5));
  }
  ctx.strokeStyle = '#6a9e8e';
  ctx.stroke();
  ctx.beginPath();
  for (let i = offset; i < frames.length; i += step) {
    let low = i;
    let high = i;
    const end = Math.min(i + step, frames.length);
    for (let j = i + 1; j < end; j++) {
      if (frames[j].p < frames[low].p) low = j;
      if (frames[j].p > frames[high].p) high = j;
    }
    const first = Math.min(low, high);
    const last = Math.max(low, high);
    ctx.lineTo(x(first * .032), y(frames[first].p));
    if (last !== first) ctx.lineTo(x(last * .032), y(frames[last].p));
  }
  ctx.strokeStyle = '#83eac4';
  ctx.lineWidth = 2;
  ctx.stroke();
  const coincident = start === end;
  ctx.setLineDash(coincident ? [6, 6] : [6, 4]);
  for (const [threshold, color, phase] of [[start, '#9bc6ff', 0], [end, '#ffc294', 6]]) {
    ctx.lineDashOffset = coincident ? phase : 0;
    ctx.strokeStyle = color;
    ctx.beginPath();
    ctx.moveTo(left, y(threshold));
    ctx.lineTo(right, y(threshold));
    ctx.stroke();
  }
  ctx.restore();
}

