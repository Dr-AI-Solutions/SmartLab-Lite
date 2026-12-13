config.module = config.module || {};
config.module.rules = config.module.rules || [];
config.module.rules.push({
    test: /pdf\.worker(\.min)?\.js$/,
    type: "asset/resource",
    generator: {
        filename: "pdf.worker.min.js"
    }
});
