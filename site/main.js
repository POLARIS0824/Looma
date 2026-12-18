const header = document.querySelector("[data-header]");
const darkSections = Array.from(document.querySelectorAll('[data-header-theme="dark"]'));

let headerFrame = 0;
function updateHeader() {
  headerFrame = 0;
  const probe = 44;
  const overDark = darkSections.some((section) => {
    const rect = section.getBoundingClientRect();
    return rect.top <= probe && rect.bottom > probe;
  });
  header.classList.toggle("is-scrolled", window.scrollY > 16);
  header.classList.toggle("is-inverse", overDark);
}
function requestHeaderUpdate() {
  if (!headerFrame) headerFrame = requestAnimationFrame(updateHeader);
}
window.addEventListener("scroll", requestHeaderUpdate, { passive: true });
window.addEventListener("resize", requestHeaderUpdate);
updateHeader();

const revealItems = document.querySelectorAll("[data-reveal]");
if ("IntersectionObserver" in window) {
  const revealObserver = new IntersectionObserver(
    (entries, observer) => {
      entries.forEach((entry) => {
        if (!entry.isIntersecting) return;
        entry.target.classList.add("is-visible");
        observer.unobserve(entry.target);
      });
    },
    { rootMargin: "0px 0px -8% 0px", threshold: 0.08 }
  );
  revealItems.forEach((item) => revealObserver.observe(item));
} else {
  revealItems.forEach((item) => item.classList.add("is-visible"));
}

  const graph = document.querySelector(".graph");
  if (graph) {
    const nodeElements = Array.from(graph.querySelectorAll(".graph-node"));
    const positions = nodeElements.map((node) => ({
      x: (parseFloat(node.style.getPropertyValue("--x")) / 100) * 700,
      y: (parseFloat(node.style.getPropertyValue("--y")) / 100) * 600,
    }));
    const edges = [
      [0, 1], [0, 2], [0, 3], [0, 4], [1, 2], [1, 3], [2, 3], [2, 4], [3, 4],
      [5, 6], [5, 7], [5, 8], [5, 9], [5, 10], [6, 8], [6, 9], [7, 9], [8, 9], [9, 10], [7, 10],
      [11, 12], [11, 13], [11, 14], [11, 15], [12, 14], [12, 15], [13, 14], [14, 15],
      [0, 5], [2, 11], [7, 11], [5, 12], [10, 14],
    ];

  const lineLayer = graph.querySelector(".graph__lines");
  const svgNS = "http://www.w3.org/2000/svg";
  const lines = [];
  const lineGroupForEdge = ([start, end]) => {
    const startNode = nodeElements[start];
    const endNode = nodeElements[end];
    return startNode.dataset.group === endNode.dataset.group ? startNode.dataset.group : "weave";
  };

  edges.forEach(([start, end]) => {
    const line = document.createElementNS(svgNS, "line");
    line.setAttribute("x1", String(positions[start].x));
    line.setAttribute("y1", String(positions[start].y));
    line.setAttribute("x2", String(positions[end].x));
    line.setAttribute("y2", String(positions[end].y));
    line.dataset.group = lineGroupForEdge([start, end]);
    lineLayer.appendChild(line);
    lines.push(line);
  });

  const queries = Array.from(document.querySelectorAll(".query"));
  const result = document.querySelector(".result");
  const resultPath = result.querySelector(".result__path");
  const resultTitle = result.querySelector(".result__title");
  const resultBody = result.querySelector(".result__body");
  const noteData = {
    "cold-brew": {
      group: "drink",
      path: "Cold brew.md",
      title: "Cold brew",
      body: "100 g coarse ground coffee · 1 L cold water · 14 hours in the fridge. Filter twice. Mix 1:1 with milk.",
    },
    zettelkasten: {
      group: "ideas",
      path: "Reading/Zettelkasten method.md",
      title: "Zettelkasten method",
      body: "A Zettelkasten is a set of small notes. Each note holds one idea and links to related ideas.",
    },
    "weekly-review": {
      group: "weekly",
      path: "Journal/Weekly review.md",
      title: "Weekly review",
      body: "Finish Looma roadmap items under Now, then plan a design pass.",
    },
  };

  function selectNote(note, animate) {
    const data = noteData[note];
    if (!data) return;
    queries.forEach((button) => {
      button.setAttribute("aria-pressed", String(button.dataset.note === note));
    });
    nodeElements.forEach((node) => {
      const matchesGroup = node.dataset.group === data.group;
      const isTarget = node.dataset.note === note;
      node.classList.toggle("is-lit", matchesGroup);
      node.classList.toggle("is-dim", !matchesGroup);
      node.classList.toggle("is-target", isTarget);
    });
    lines.forEach((line) => {
      if (line.dataset.group === "weave") {
        line.classList.remove("is-lit", "is-dim");
        return;
      }
      const matchesGroup = line.dataset.group === data.group;
      line.classList.toggle("is-lit", matchesGroup);
      line.classList.toggle("is-dim", !matchesGroup);
    });
    resultPath.textContent = data.path;
    resultTitle.textContent = data.title;
    resultBody.textContent = data.body;
    if (animate) {
      result.classList.remove("is-refreshing");
      void result.offsetWidth;
      result.classList.add("is-refreshing");
    }
  }

  queries.forEach((button) => {
    button.addEventListener("click", () => selectNote(button.dataset.note, true));
  });
  result.addEventListener("animationend", () => result.classList.remove("is-refreshing"));
  selectNote("cold-brew", false);
}

const rail = document.querySelector(".gallery__rail");
if (rail) {
  const previousButton = document.querySelector("[data-rail-prev]");
  const nextButton = document.querySelector("[data-rail-next]");
  const reduceMotion = window.matchMedia("(prefers-reduced-motion: reduce)");
  let railFrame = 0;

  function railStep() {
    const card = rail.querySelector(".shot");
    if (!card) return 0;
    const gap = parseFloat(getComputedStyle(rail).columnGap) || 0;
    return card.getBoundingClientRect().width + gap;
  }

  function updateRailButtons() {
    railFrame = 0;
    const maxScroll = rail.scrollWidth - rail.clientWidth - 2;
    if (previousButton) previousButton.disabled = rail.scrollLeft <= 2;
    if (nextButton) nextButton.disabled = rail.scrollLeft >= maxScroll;
  }

  function requestRailUpdate() {
    if (!railFrame) railFrame = requestAnimationFrame(updateRailButtons);
  }

  function scrollRail(direction) {
    rail.scrollBy({
      left: railStep() * direction,
      behavior: reduceMotion.matches ? "auto" : "smooth",
    });
  }

  previousButton?.addEventListener("click", () => scrollRail(-1));
  nextButton?.addEventListener("click", () => scrollRail(1));
  rail.addEventListener("scroll", requestRailUpdate, { passive: true });
  window.addEventListener("resize", requestRailUpdate);
  window.addEventListener("load", requestRailUpdate);
  document.fonts?.ready.then(requestRailUpdate);
  updateRailButtons();
}

window.addEventListener("load", requestHeaderUpdate);
document.fonts?.ready?.then(requestHeaderUpdate);
