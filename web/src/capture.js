class StudioCapture extends AudioWorkletProcessor {
  constructor() {
    super();
    this.block = new Float32Array(1024);
    this.used = 0;
    this.closed = false;
    this.port.onmessage = () => {
      this.closed = true;
      if (this.used) this.send(this.block.slice(0, this.used));
      this.port.postMessage(null);
    };
  }
  send(block) {
    this.port.postMessage(block, [block.buffer]);
  }
  process(inputs) {
    const channels = inputs[0];
    if (this.closed || !channels?.length) return true;
    for (let i = 0; i < channels[0].length; i++) {
      let sum = 0;
      for (const channel of channels) sum += channel[i];
      this.block[this.used++] = sum / channels.length;
      if (this.used === this.block.length) {
        this.send(this.block);
        this.block = new Float32Array(1024);
        this.used = 0;
      }
    }
    return true;
  }
}
registerProcessor('studio-capture', StudioCapture);

