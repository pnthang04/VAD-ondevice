const maxBytes = 60 * 1024 * 1024;
const invalid = 'Chọn tệp WAV PCM 16-bit, mono hoặc stereo, từ 16 đến 192 kHz.';

export async function openWav(blob) {
  if (blob.size > maxBytes) throw new Error('Tệp vượt quá 60 MiB.');
  const read = async (at, size) => new DataView(await blob.slice(at, at + size).arrayBuffer());
  if (blob.size < 44) throw new Error(invalid);
  const header = await read(0, 12);
  const limit = header.getUint32(4, true) + 8;
  if (header.getUint32(0) !== 0x52494646 || header.getUint32(8) !== 0x57415645 || limit > blob.size) {
    throw new Error(invalid);
  }
  let rate, channels, data;
  for (let at = 12, chunks = 0; at + 8 <= limit && chunks < 256; chunks++) {
    const chunk = await read(at, 8);
    const id = chunk.getUint32(0);
    const size = chunk.getUint32(4, true);
    const start = at + 8;
    at = start + size + size % 2;
    if (at > limit) throw new Error(invalid);
    if (id === 0x666d7420 && size >= 16 && !rate) {
      const format = await read(start, 16);
      channels = format.getUint16(2, true);
      rate = format.getUint32(4, true);
      if (format.getUint16(0, true) !== 1 || ![1, 2].includes(channels) ||
          rate < 16000 || rate > 192000 || format.getUint16(14, true) !== 16 ||
          format.getUint16(12, true) !== channels * 2 || format.getUint32(8, true) !== rate * channels * 2) {
        throw new Error(invalid);
      }
    }
    if (id === 0x64617461 && !data) data = {start, size};
    if (rate && data) break;
  }
  const stride = channels * 2;
  if (!rate || !data?.size || data.size % stride) throw new Error(invalid);
  const length = data.size / stride;
  if (length > rate * 900) throw new Error('Chọn tệp dài tối đa 15 phút.');
  return {
    original: blob.slice(0, blob.size, 'audio/wav'),
    pcm: blob.slice(data.start, data.start + data.size),
    rate, channels, length,
    async block(offset, count) {
      const view = await read(data.start + offset * stride, count * stride);
      const samples = new Float32Array(count);
      for (let i = 0; i < count; i++) {
        let sample = view.getInt16(i * stride, true);
        if (channels === 2) sample += view.getInt16(i * stride + 2, true);
        samples[i] = sample / (32768 * channels);
      }
      return samples;
    }
  };
}
