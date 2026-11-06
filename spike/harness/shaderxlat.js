// Host side of tools/shaderxlat: loads the wasm and exposes globalThis.mcwebShaderTranslate(request) -> response.
// Request/response formats are documented in tools/shaderxlat/src/lib.rs (`handle`).
(function () {
  let exp = null;
  const enc = new TextEncoder(), dec = new TextDecoder();

  globalThis.mcwebShaderXlatInit = function (wasmBytes) {
    const module = new WebAssembly.Module(wasmBytes);
    exp = new WebAssembly.Instance(module, {}).exports;
  };

  globalThis.mcwebShaderTranslate = function (request) {
    if (!exp) throw new Error('shaderxlat is not initialised (call mcwebShaderXlatInit first)');
    const bytes = enc.encode(request);
    const inPtr = exp.xlat_alloc(bytes.length);
    new Uint8Array(exp.memory.buffer, inPtr, bytes.length).set(bytes);
    const outPtr = exp.xlat_translate(inPtr, bytes.length);
    const len = new DataView(exp.memory.buffer).getUint32(outPtr, true);
    const text = dec.decode(new Uint8Array(exp.memory.buffer, outPtr + 4, len));
    exp.xlat_free(outPtr, len + 4);
    exp.xlat_free(inPtr, bytes.length);
    return text;
  };
})();
