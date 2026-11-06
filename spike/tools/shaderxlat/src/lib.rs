use naga::back::wgsl;
use naga::front::glsl;
use naga::valid::{Capabilities, ValidationFlags, Validator};
use naga::ShaderStage;

pub mod rewrite;
pub use rewrite::Declared;

/// A stage input or output.
#[derive(Debug, Clone)]
pub struct Io {
    pub name: String,
    pub location: u32,
    /// "float", "int", "uint" or "bool"
    pub base: &'static str,
    /// 1 for scalars, else the vector size
    pub size: u32,
    pub flat: bool,
}

#[derive(Debug)]
pub struct Translation {
    pub wgsl: String,
    pub declared: Vec<Declared>,
    pub inputs: Vec<Io>,
    pub outputs: Vec<Io>,
}

fn scalar_base(s: &naga::Scalar) -> &'static str {
    match s.kind {
        naga::ScalarKind::Float => "float",
        naga::ScalarKind::Sint => "int",
        naga::ScalarKind::Uint => "uint",
        naga::ScalarKind::Bool => "bool",
        _ => "float",
    }
}

fn io_of(module: &naga::Module, name: Option<&str>, ty: naga::Handle<naga::Type>, binding: &Option<naga::Binding>, out: &mut Vec<Io>) {
    match (binding, &module.types[ty].inner) {
        (Some(naga::Binding::Location { location, interpolation, .. }), inner) => {
            let (base, size) = match inner {
                naga::TypeInner::Scalar(s) => (scalar_base(s), 1),
                naga::TypeInner::Vector { size, scalar } => (scalar_base(scalar), *size as u32),
                _ => ("float", 1),
            };
            out.push(Io {
                name: name.unwrap_or("").to_string(),
                location: *location,
                base,
                size,
                flat: matches!(interpolation, Some(naga::Interpolation::Flat)),
            });
        }
        (None, naga::TypeInner::Struct { members, .. }) => {
            for m in members {
                io_of(module, m.name.as_deref(), m.ty, &m.binding, out);
            }
        }
        _ => {} // builtins
    }
}

pub fn translate(stage: ShaderStage, source: &str, defines: &[(String, String)]) -> Result<Translation, String> {
    let (pre, declared) = rewrite::rewrite(source, stage == ShaderStage::Vertex, defines);
    let mut options = glsl::Options::from(stage);
    for (k, v) in defines {
        options.defines.insert(k.clone(), v.clone());
    }
    let mut frontend = glsl::Frontend::default();
    let module = frontend.parse(&options, &pre).map_err(|e| format!("parse: {e:?}"))?;
    let info = Validator::new(ValidationFlags::all(), Capabilities::all())
        .validate(&module)
        .map_err(|e| format!("validate: {e:?}"))?;
    let wgsl = wgsl::write_string(&module, &info, wgsl::WriterFlags::empty()).map_err(|e| format!("wgsl: {e:?}"))?;
    // The text is what the browser will compile, so make sure naga itself accepts it back.
    let reparsed = naga::front::wgsl::parse_str(&wgsl).map_err(|e| format!("wgsl round trip: {}", e.emit_to_string(&wgsl)))?;
    Validator::new(ValidationFlags::all(), Capabilities::all())
        .validate(&reparsed)
        .map_err(|e| format!("wgsl round trip validate: {e:?}"))?;
    let (mut inputs, mut outputs) = (Vec::new(), Vec::new());
    // Reflection only lists resources the entry point actually touches.
    let mut used = std::collections::HashSet::new();
    if !module.entry_points.is_empty() {
        let fi = info.get_entry_point(0);
        for (handle, g) in module.global_variables.iter() {
            if let Some(rb) = &g.binding {
                if !fi[handle].is_empty() {
                    used.insert(rb.binding);
                }
            }
        }
    }
    let declared: Vec<Declared> = declared
        .into_iter()
        .filter(|d| used.contains(&d.binding) || (d.kind != "block" && d.kind != "buffer" && used.contains(&(d.binding + 1))))
        .collect();
    if let Some(ep) = module.entry_points.first() {
        for a in &ep.function.arguments {
            io_of(&module, a.name.as_deref(), a.ty, &a.binding, &mut inputs);
        }
        if let Some(r) = &ep.function.result {
            io_of(&module, None, r.ty, &r.binding, &mut outputs);
        }
    }
    inputs.sort_by_key(|i| i.location);
    outputs.sort_by_key(|i| i.location);
    Ok(Translation { wgsl, declared, inputs, outputs })
}

/// Text form shared with the host: `OK` then `D`/`I`/`O` lines then `W` and the WGSL; or `ERR` and a message.
pub fn encode(t: &Result<Translation, String>) -> String {
    match t {
        Err(e) => format!("ERR\n{e}"),
        Ok(t) => {
            let mut s = String::from("OK\n");
            for d in &t.declared {
                s.push_str(&format!("D\t{}\t{}\t{}\n", d.name, d.kind, d.binding));
            }
            for (tag, list) in [("I", &t.inputs), ("O", &t.outputs)] {
                for i in list {
                    s.push_str(&format!("{tag}\t{}\t{}\t{}\t{}\t{}\n", i.location, i.name, i.base, i.size, i.flat as u8));
                }
            }
            s.push_str("W\n");
            s.push_str(&t.wgsl);
            s
        }
    }
}

/// Request: `vertex|fragment\n`, define count, that many `KEY\tVALUE` lines, then the GLSL.
pub fn handle(request: &str) -> String {
    let mut lines = request.splitn(3, '\n');
    let stage = match lines.next() {
        Some("vertex") => ShaderStage::Vertex,
        Some("fragment") => ShaderStage::Fragment,
        other => return format!("ERR\nbad stage {other:?}"),
    };
    let n: usize = lines.next().and_then(|x| x.parse().ok()).unwrap_or(0);
    let rest = lines.next().unwrap_or("");
    let mut defines = Vec::new();
    let mut it = rest.splitn(n + 1, '\n');
    for _ in 0..n {
        let l = it.next().unwrap_or("");
        let (k, v) = l.split_once('\t').unwrap_or((l, "1"));
        defines.push((k.to_string(), v.to_string()));
    }
    let source = it.next().unwrap_or("");
    encode(&translate(stage, source, &defines))
}

#[cfg(target_arch = "wasm32")]
mod ffi {
    #[no_mangle]
    pub extern "C" fn xlat_alloc(n: usize) -> *mut u8 {
        let mut v = Vec::<u8>::with_capacity(n.max(1));
        let p = v.as_mut_ptr();
        std::mem::forget(v);
        p
    }

    #[no_mangle]
    pub unsafe extern "C" fn xlat_free(p: *mut u8, cap: usize) {
        drop(Vec::from_raw_parts(p, 0, cap.max(1)));
    }

    /// Returns a buffer holding `u32 len` (little endian) then the response bytes; free it with `xlat_free(p, len + 4)`.
    #[no_mangle]
    pub unsafe extern "C" fn xlat_translate(ptr: *const u8, len: usize) -> *mut u8 {
        let req = String::from_utf8_lossy(std::slice::from_raw_parts(ptr, len)).into_owned();
        let resp = super::handle(&req).into_bytes();
        let out = xlat_alloc(resp.len() + 4);
        std::ptr::copy_nonoverlapping((resp.len() as u32).to_le_bytes().as_ptr(), out, 4);
        std::ptr::copy_nonoverlapping(resp.as_ptr(), out.add(4), resp.len());
        out
    }
}
