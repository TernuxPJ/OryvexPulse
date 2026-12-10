fn main() {
    println!("cargo:rerun-if-changed=installer/windows/assets/app.ico");
    #[cfg(windows)]
    {
        if std::env::var("CARGO_CFG_TARGET_OS").as_deref() == Ok("windows") {
            let mut res = winresource::WindowsResource::new();
            res.set_icon("installer/windows/assets/app.ico");
            res.set("ProductName", "OryvexPulse");
            res.set("FileDescription", "OryvexPulse Desktop VPN");
            res.set("CompanyName", "Oryvex");
            if let Err(err) = res.compile() {
                panic!("Failed to compile Windows icon resource: {err}");
            }
        }
    }
}
