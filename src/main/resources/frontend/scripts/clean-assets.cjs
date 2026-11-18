// Only generated flat asset files; preserve tracked recipe illustrations and all other resources.
const fs = require("node:fs");
const path = require("node:path");
const root = path.resolve(__dirname, "../../../../..");
for (const relative of [
    "src/main/resources/static/assets",
    "target/classes/static/assets",
]) {
    const directory = path.resolve(root, relative);
    if (path.relative(root, directory).startsWith(".."))
        throw new Error("Asset directory escaped the project");
    if (!fs.existsSync(directory)) continue;
    const realRelative = path.relative(
        fs.realpathSync(root),
        fs.realpathSync(directory),
    );
    if (realRelative.startsWith("..") || path.isAbsolute(realRelative))
        throw new Error("Asset directory resolves outside the project");
    for (const entry of fs.readdirSync(directory, {withFileTypes: true})) {
        if (entry.isFile()) fs.unlinkSync(path.join(directory, entry.name));
    }
}
