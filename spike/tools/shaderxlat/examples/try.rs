use std::path::Path;
fn expand(src: &str, root: &Path, depth: u32) -> String {
    let mut out = String::new();
    for line in src.lines() {
        let t = line.trim();
        if let Some(rest) = t.strip_prefix("#include <minecraft:") {
            let name = rest.trim_end_matches('>');
            let inc = std::fs::read_to_string(root.join("include").join(name)).expect(name);
            assert!(depth < 16);
            out.push_str(&expand(&inc, root, depth + 1));
        } else { out.push_str(line); out.push('\n'); }
    }
    out
}
fn main() {
    let a: Vec<String> = std::env::args().collect();
    let root = Path::new(&a[1]);
    let defines: Vec<(String, String)> = a[3..].iter().map(|d| match d.split_once('=') { Some((k, v)) => (k.to_string(), v.to_string()), None => (d.clone(), "1".to_string()) }).collect();
    let f = root.join(&a[2]);
    let stage = if a[2].ends_with(".vsh") { naga::ShaderStage::Vertex } else { naga::ShaderStage::Fragment };
    let src = expand(&std::fs::read_to_string(&f).unwrap(), root, 0);
    match shaderxlat::translate(stage, &src, &defines) {
        Ok(t) => { println!("{}", t.wgsl); println!("// {:?}", t.declared); println!("// in {:?}", t.inputs); println!("// out {:?}", t.outputs) }
        Err(e) => { println!("ERR {e}"); std::process::exit(1) }
    }
}
