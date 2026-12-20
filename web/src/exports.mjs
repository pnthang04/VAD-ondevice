function header(rate, channels, bytes) {
  const view = new DataView(new ArrayBuffer(44));
  const text = (offset, word) => [...word].forEach((char, index) => view.setUint8(offset + index, char.charCodeAt(0)));
  text(0, 'RIFF');
  view.setUint32(4, 36 + bytes, true);
  text(8, 'WAVEfmt ');
  view.setUint32(16, 16, true);
  view.setUint16(20, 1, true);
  view.setUint16(22, channels, true);
  view.setUint32(24, rate, true);
  view.setUint32(28, rate * channels * 2, true);
  view.setUint16(32, channels * 2, true);
  view.setUint16(34, 16, true);
  text(36, 'data');
  view.setUint32(40, bytes, true);
  return view.buffer;
}

export function pcmBlock(samples) {
  const view = new DataView(new ArrayBuffer(samples.length * 2));
  for (let i = 0; i < samples.length; i++) {
    view.setInt16(i * 2, Math.max(-32768, Math.min(32767, Math.round(samples[i] * 32768))), true);
  }
  return new Blob([view.buffer]);
}

export function encodeWav({pcm, rate, channels, length}, ranges = [[0, length / rate]]) {
  const byteOffset = time => Math.min(length, Math.round(time * rate)) * channels * 2;
  const parts = ranges.map(([a, b]) => pcm.slice(byteOffset(a), byteOffset(b)));
  const bytes = parts.reduce((size, part) => size + part.size, 0);
  return new Blob([header(rate, channels, bytes), ...parts], {type: 'audio/wav'});
}

function timestamp(seconds) {
  const ms = Math.round(seconds * 1000);
  const parts = [Math.floor(ms / 3600000), Math.floor(ms / 60000) % 60, Math.floor(ms / 1000) % 60];
  return parts.map(value => String(value).padStart(2, '0')).join(':') + ',' + String(ms % 1000).padStart(3, '0');
}
export function subtitles(segments) {
  return segments.map(([start, end], index) =>
    (index + 1) + '\n' + timestamp(start) + ' --> ' + timestamp(end) + '\nĐoạn nói ' + (index + 1) + '\n'
  ).join('\n');
}

