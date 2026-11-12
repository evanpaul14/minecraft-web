//! Source-level rewrite of the game's GLSL 330 into the dialect naga's GLSL frontend understands.
//!
//! naga has no combined `sampler2D`, no texel buffers and no `gl_PointSize`, and wants explicit bindings. WebGPU needs
//! the same split anyway, so each `sampler2D X` becomes `texture2D X_t` + `sampler X_s` everywhere it appears.

use std::collections::BTreeMap;

#[derive(Debug, Clone, PartialEq)]
pub struct Declared {
    pub name: String,
    /// `block`, `texture2D`, `textureCube`, `buffer` (read-only storage standing in for a texel buffer)
    pub kind: String,
    /// Binding of the block/buffer/texture. A sampler's own binding is `binding + 1`.
    pub binding: u32,
}

#[derive(Clone, Debug, PartialEq)]
enum K { Ident, Num, Punct, Space }

#[derive(Clone, Debug)]
struct T { k: K, s: String }

fn strip_comments(src: &str) -> String {
    let b: Vec<char> = src.chars().collect();
    let mut out = String::with_capacity(src.len());
    let mut i = 0;
    while i < b.len() {
        if b[i] == '/' && i + 1 < b.len() && b[i + 1] == '/' {
            while i < b.len() && b[i] != '\n' { i += 1; }
        } else if b[i] == '/' && i + 1 < b.len() && b[i + 1] == '*' {
            i += 2;
            while i + 1 < b.len() && !(b[i] == '*' && b[i + 1] == '/') { if b[i] == '\n' { out.push('\n'); } i += 1; }
            i += 2;
            out.push(' ');
        } else { out.push(b[i]); i += 1; }
    }
    out
}

fn tokenize(src: &str) -> Vec<T> {
    let c: Vec<char> = src.chars().collect();
    let mut v = Vec::new();
    let mut i = 0;
    while i < c.len() {
        let ch = c[i];
        let start = i;
        let k = if ch.is_whitespace() {
            while i < c.len() && c[i].is_whitespace() { i += 1; }
            K::Space
        } else if ch.is_alphabetic() || ch == '_' {
            while i < c.len() && (c[i].is_alphanumeric() || c[i] == '_') { i += 1; }
            K::Ident
        } else if ch.is_ascii_digit() || (ch == '.' && i + 1 < c.len() && c[i + 1].is_ascii_digit()) {
            while i < c.len() && (c[i].is_alphanumeric() || c[i] == '.' || ((c[i] == '+' || c[i] == '-') && matches!(c[i - 1], 'e' | 'E') && !c[start..i].iter().any(|x| *x == 'x'))) { i += 1; }
            K::Num
        } else { i += 1; K::Punct };
        v.push(T { k, s: c[start..i].iter().collect() });
    }
    v
}

fn sampler_kind(t: &str) -> Option<&'static str> {
    match t {
        "sampler2D" => Some("texture2D"),
        "samplerCube" => Some("textureCube"),
        "isamplerBuffer" => Some("buffer"),
        _ => None,
    }
}

/// Index of the next/previous non-space token.
fn next_sig(t: &[T], mut i: usize) -> Option<usize> { i += 1; while i < t.len() { if t[i].k != K::Space { return Some(i); } i += 1; } None }
fn prev_sig(t: &[T], i: usize) -> Option<usize> { let mut j = i; while j > 0 { j -= 1; if t[j].k != K::Space { return Some(j); } } None }

pub fn rewrite(source: &str, vertex: bool, defines: &[(String, String)]) -> (String, Vec<Declared>) {
    // Directive lines stay verbatim; the code between them is rewritten as one token stream.
    let src = strip_comments(source);
    let mut segs: Vec<(bool, String)> = Vec::new(); // (is_directive, text)
    for line in src.lines() {
        let directive = line.trim_start().starts_with('#');
        match segs.last_mut() {
            Some((d, s)) if !directive && !*d => { s.push_str(line); s.push('\n'); }
            _ => segs.push((directive, format!("{line}\n"))),
        }
    }

    // naga cannot size an array with a `const int` local; fold those that evaluate to an integer.
    let int_consts = fold_int_consts(&segs, defines);

    // Pass 1: sampler declarations, by name.
    let mut samplers: BTreeMap<String, &'static str> = BTreeMap::new();
    let mut toks: Vec<Vec<T>> = segs.iter().map(|(d, s)| if *d { Vec::new() } else { tokenize(s) }).collect();
    if vertex {
        // WGSL forbids implicit-derivative sampling outside fragment shaders; GLSL's vertex `texture` is LOD 0.
        for seg in toks.iter_mut() {
            let mut i = 0;
            while i < seg.len() {
                if seg[i].k == K::Ident && seg[i].s == "texture" {
                    if let Some(op) = next_sig(seg, i) {
                        if seg[op].s == "(" {
                            let (mut depth, mut j) = (0, op);
                            while j < seg.len() { if seg[j].s == "(" { depth += 1; } if seg[j].s == ")" { depth -= 1; if depth == 0 { break; } } j += 1; }
                            if j < seg.len() {
                                seg[i].s = "textureLod".into();
                                seg.insert(j, T { k: K::Punct, s: ", 0.0".into() });
                            }
                        }
                    }
                }
                i += 1;
            }
        }
    }
    // Declarations can only be found if the stream is looked at as a whole.
    let all: Vec<T> = toks.iter().flatten().cloned().collect();
    for i in 0..all.len() {
        if all[i].k == K::Ident {
            if let Some(kind) = sampler_kind(&all[i].s) {
                if let Some(n) = next_sig(&all, i) {
                    if all[n].k == K::Ident { samplers.insert(all[n].s.clone(), kind); }
                }
            }
        }
    }

    // Pass 2: rewrite.
    let mut declared = Vec::new();
    let mut binding = 0u32;
    let mut out = String::new();
    for (si, (is_dir, text)) in segs.iter().enumerate() {
        if *is_dir {
            let t = text.trim_start();
            if t.starts_with("#version") { out.push_str("#version 450\n"); }
            else if t.starts_with("#extension") { out.push('\n'); }
            else { out.push_str(text); }
            continue;
        }
        let t = std::mem::take(&mut toks[si]);
        let mut i = 0;
        while i < t.len() {
            let tk = &t[i];
            // layout(std140) uniform Name {   -> add binding
            if tk.k == K::Ident && tk.s == "layout" {
                if let Some(op) = next_sig(&t, i) {
                    if t[op].s == "(" {
                        let mut j = op; let mut depth = 0;
                        while j < t.len() { if t[j].s == "(" { depth += 1; } if t[j].s == ")" { depth -= 1; if depth == 0 { break; } } j += 1; }
                        if let Some(u) = next_sig(&t, j) {
                            if t[u].s == "uniform" {
                                if let Some(nm) = next_sig(&t, u) {
                                    if t[nm].k == K::Ident && sampler_kind(&t[nm].s).is_none() {
                                        let quals: String = t[op + 1..j].iter().map(|x| x.s.as_str()).collect();
                                        out.push_str(&format!("layout({quals}, binding = {binding}) uniform "));
                                        declared.push(Declared { name: t[nm].s.clone(), kind: "block".into(), binding });
                                        binding += 1;
                                        i = nm; continue;
                                    }
                                }
                            }
                        }
                    }
                }
            }
            // uniform sampler2D Name ;
            if tk.k == K::Ident && tk.s == "uniform" {
                if let Some(ty) = next_sig(&t, i) {
                    if let Some(kind) = sampler_kind(&t[ty].s) {
                        if let Some(nm) = next_sig(&t, ty) {
                            let name = t[nm].s.clone();
                            if kind == "buffer" {
                                // One texel per byte: the game's only texel buffer (CloudRenderer's CloudFaces) is RED8I, and
                                // storage buffers have no 8-bit element type, so fetch the word and sign-extend the byte.
                                // WebGpuRenderPipeline warns if a texel buffer with another format ever shows up.
                                out.push_str(&format!(
                                    "layout(std430, binding = {binding}) readonly buffer {name}_Block {{ int {name}_data[]; }};\nivec4 {name}_fetch(int i) {{ int w = {name}_data[i >> 2]; return ivec4((w << (24 - 8 * (i & 3))) >> 24, 0, 0, 1); }}\n"
                                ));
                                declared.push(Declared { name, kind: "buffer".into(), binding });
                                binding += 1;
                            } else {
                                out.push_str(&format!(
                                    "layout(binding = {}) uniform {kind} {name}_t;\nlayout(binding = {}) uniform sampler {name}_s;\n",
                                    binding, binding + 1
                                ));
                                declared.push(Declared { name, kind: kind.into(), binding });
                                binding += 2;
                            }
                            // skip to and past ';'
                            let mut j = nm; while j < t.len() && t[j].s != ";" { j += 1; }
                            i = j + 1; continue;
                        }
                    }
                }
            }
            if tk.k == K::Ident {
                // function parameter: sampler2D name
                if let Some(kind) = sampler_kind(&tk.s) {
                    if let Some(nm) = next_sig(&t, i) {
                        let name = &t[nm].s;
                        if kind != "buffer" {
                            out.push_str(&format!("{kind} {name}_t, sampler {name}_s"));
                            i = nm + 1; continue;
                        }
                    }
                }
                // `[ConstName]` array size
                if let Some(v) = int_consts.get(&tk.s) {
                    let p = prev_sig(&t, i).map(|p| t[p].s.as_str()).unwrap_or("");
                    let n = next_sig(&t, i).map(|n| t[n].s.as_str()).unwrap_or("");
                    if p == "[" && n == "]" { out.push_str(&v.to_string()); i += 1; continue; }
                }
                // use of a sampler name
                if let Some(kind) = samplers.get(&tk.s) {
                    let prev = prev_sig(&t, i).and_then(|p| if t[p].s == "(" { prev_sig(&t, p) } else { None });
                    let func = prev.map(|p| t[p].s.as_str()).unwrap_or("");
                    let name = &tk.s;
                    if *kind == "buffer" {
                        // texelFetch(Name, i)  ->  Name_fetch(i)
                        out.push_str(name); i += 1; continue;
                    }
                    let ctor = if *kind == "texture2D" { "sampler2D" } else { "samplerCube" };
                    match func {
                        "texture" | "textureLod" | "textureProj" | "textureGrad" | "textureOffset" | "textureProjLod" =>
                            out.push_str(&format!("{ctor}({name}_t, {name}_s)")),
                        "texelFetch" | "textureSize" | "texelFetchOffset" | "textureQueryLevels" => out.push_str(&format!("{name}_t")),
                        _ => out.push_str(&format!("{name}_t, {name}_s")),
                    }
                    i += 1; continue;
                }
                // texelFetch(Buffer, ...) -> Buffer_fetch(...)
                if tk.s == "texelFetch" {
                    if let Some(op) = next_sig(&t, i) {
                        if t[op].s == "(" {
                            if let Some(a) = next_sig(&t, op) {
                                if samplers.get(&t[a].s) == Some(&"buffer") {
                                    out.push_str(&format!("{}_fetch(", t[a].s));
                                    // skip the following comma
                                    let c = next_sig(&t, a).unwrap();
                                    i = c + 1; continue;
                                }
                            }
                        }
                    }
                }
                if matches!(tk.s.as_str(), "gl_VertexIndex" | "gl_InstanceIndex") {
                    out.push_str(&format!("int({})", tk.s)); i += 1; continue;
                }
                // gl_PointSize = ...;  (WebGPU has no point size)
                if tk.s == "gl_PointSize" {
                    let mut j = i; while j < t.len() && t[j].s != ";" { j += 1; }
                    i = j + 1; continue;
                }
                // `T[] name = T[](a, b, c)`: size the array from its initializer
                if next_sig(&t, i).map(|n| t[n].s == "[").unwrap_or(false) {
                    if let Some(rb) = next_sig(&t, next_sig(&t, i).unwrap()) {
                        if t[rb].s == "]" {
                            if let Some(nm) = next_sig(&t, rb) {
                                if t[nm].k == K::Ident {
                                    // find `= T[] (`
                                    let mut j = nm;
                                    while j < t.len() && t[j].s != ";" && t[j].s != "=" { j += 1; }
                                    if j < t.len() && t[j].s == "=" {
                                        let mut p = j; while p < t.len() && t[p].s != "(" { p += 1; }
                                        let (mut depth, mut count, mut any) = (0, 0, false);
                                        let mut q = p;
                                        while q < t.len() {
                                            match t[q].s.as_str() {
                                                "(" => { depth += 1; }
                                                ")" => { depth -= 1; if depth == 0 { break; } }
                                                "," if depth == 1 => count += 1,
                                                _ => if depth >= 1 && t[q].k != K::Space { any = true; }
                                            }
                                            q += 1;
                                        }
                                        let n = if any { count + 1 } else { 0 };
                                        // emit `T name[n] = T[n](...` : rewrite both `[]`
                                        out.push_str(&format!("{}[{n}] ", t[i].s));
                                        // copy name..up to the initializer's own `[]`, patching it too
                                        let mut k = nm;
                                        let mut s2 = String::new();
                                        while k < t.len() {
                                            if t[k].s == "[" && next_sig(&t, k).map(|x| t[x].s == "]").unwrap_or(false) && k > j {
                                                s2.push_str(&format!("[{n}]")); k = next_sig(&t, k).unwrap() + 1; continue;
                                            }
                                            s2.push_str(&t[k].s);
                                            if t[k].s == ";" { break; }
                                            k += 1;
                                        }
                                        out.push_str(&s2);
                                        i = k + 1; continue;
                                    }
                                }
                            }
                        }
                    }
                }
            }
            out.push_str(&tk.s);
            i += 1;
        }
    }
    (out, declared)
}

/// Evaluates `const int NAME = <expr>;` where expr is integers, `+ - * /`, parentheses, earlier consts and numeric defines.
fn fold_int_consts(segs: &[(bool, String)], defines: &[(String, String)]) -> BTreeMap<String, i64> {
    let mut known: BTreeMap<String, i64> = BTreeMap::new();
    for (k, v) in defines {
        if let Ok(n) = v.trim().parse::<i64>() { known.insert(k.clone(), n); }
    }
    let mut out = BTreeMap::new();
    for (is_dir, text) in segs {
        if *is_dir { continue; }
        let t: Vec<T> = tokenize(text).into_iter().filter(|x| x.k != K::Space).collect();
        let mut i = 0;
        while i + 4 < t.len() {
            if t[i].s == "const" && t[i + 1].s == "int" && t[i + 2].k == K::Ident && t[i + 3].s == "=" {
                let name = t[i + 2].s.clone();
                let mut j = i + 4;
                while j < t.len() && t[j].s != ";" { j += 1; }
                if let Some(v) = eval(&t[i + 4..j], &known) { known.insert(name.clone(), v); out.insert(name, v); }
                i = j;
            }
            i += 1;
        }
    }
    out
}

fn eval(t: &[T], known: &BTreeMap<String, i64>) -> Option<i64> {
    fn expr(t: &[T], p: &mut usize, k: &BTreeMap<String, i64>) -> Option<i64> {
        let mut v = term(t, p, k)?;
        while *p < t.len() && (t[*p].s == "+" || t[*p].s == "-") {
            let op = t[*p].s.clone(); *p += 1;
            let r = term(t, p, k)?;
            v = if op == "+" { v + r } else { v - r };
        }
        Some(v)
    }
    fn term(t: &[T], p: &mut usize, k: &BTreeMap<String, i64>) -> Option<i64> {
        let mut v = atom(t, p, k)?;
        while *p < t.len() && (t[*p].s == "*" || t[*p].s == "/") {
            let op = t[*p].s.clone(); *p += 1;
            let r = atom(t, p, k)?;
            if op == "/" && r == 0 { return None; }
            v = if op == "*" { v * r } else { v / r };
        }
        Some(v)
    }
    fn atom(t: &[T], p: &mut usize, k: &BTreeMap<String, i64>) -> Option<i64> {
        let tk = t.get(*p)?;
        *p += 1;
        match tk.k {
            K::Num => tk.s.parse::<i64>().ok(),
            K::Ident => k.get(&tk.s).copied(),
            _ if tk.s == "(" => { let v = expr(t, p, k)?; if t.get(*p)?.s != ")" { return None; } *p += 1; Some(v) }
            _ if tk.s == "-" => Some(-atom(t, p, k)?),
            _ => None,
        }
    }
    let mut p = 0;
    let v = expr(t, &mut p, known)?;
    if p == t.len() { Some(v) } else { None }
}
