export function linkSources(element, text) {
    const source = text.split("\n[import:")[0];
    const nodes = [];
    let offset = 0;
    for (const match of source.matchAll(/https:\/\/[^\s<>"]+/g)) {
        const url = match[0].replace(/[.,;!?)\]]+$/, "");
        nodes.push(document.createTextNode(source.slice(offset, match.index)));
        const link = document.createElement("a");
        link.href = url;
        link.textContent = url;
        link.target = "_blank";
        link.rel = "noopener noreferrer";
        nodes.push(link);
        offset = match.index + url.length;
    }
    nodes.push(document.createTextNode(source.slice(offset)));
    element.replaceChildren(...nodes);
}

for (const element of document.querySelectorAll("[data-source-links]"))
    linkSources(element, element.textContent);
