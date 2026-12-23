"use client";

import { useEffect, useRef, useState } from "react";

/** Sharp enough on phones without making canvases too large for them. */
const MAX_DENSITY = 2;

/** Draws a PDF's pages at the width of its box times `zoom`. The PDF library is loaded only when there is one to show. */
export function PdfPages({ file, zoom, label, onPages, onError }: {
  file: Blob; zoom: number; label: string; onPages: (pages: number) => void; onError: () => void;
}) {
  const box = useRef<HTMLDivElement>(null);
  const pages = useRef<HTMLDivElement>(null);
  const [width, setWidth] = useState(0);
  const report = useRef({ onPages, onError, label });
  useEffect(() => { report.current = { onPages, onError, label }; });

  useEffect(() => {
    const element = box.current;
    if (!element) return;
    const observer = new ResizeObserver(([entry]) => setWidth(Math.floor(entry.contentRect.width)));
    observer.observe(element);
    return () => observer.disconnect();
  }, []);

  useEffect(() => {
    if (!width) return;
    // The pages already shown take the new size at once and are redrawn sharply after it.
    for (const page of pages.current?.children ?? []) (page as HTMLElement).style.width = `${zoom * 100}%`;
    let active = true;
    let release = () => {};
    // Dragging a window edge changes the width many times; draw once it settles.
    const timer = setTimeout(() => void draw().catch(() => { if (active) report.current.onError(); }), 80);

    async function draw() {
      const [pdf, data] = await Promise.all([import("pdfjs-dist/legacy/build/pdf.mjs"), file.arrayBuffer()]);
      if (!active) return;
      pdf.GlobalWorkerOptions.workerSrc = new URL("pdfjs-dist/legacy/build/pdf.worker.min.mjs", import.meta.url).toString();
      const task = pdf.getDocument({ data });
      release = () => void task.destroy();
      const document_ = await task.promise;
      if (!active) return;
      report.current.onPages(document_.numPages);
      const density = Math.min(window.devicePixelRatio || 1, MAX_DENSITY);
      const drawn: HTMLCanvasElement[] = [];
      for (let number = 1; number <= document_.numPages; number++) {
        const page = await document_.getPage(number);
        if (!active) return;
        const scale = (width * zoom) / page.getViewport({ scale: 1 }).width;
        const viewport = page.getViewport({ scale: scale * density });
        const canvas = document.createElement("canvas");
        canvas.width = Math.floor(viewport.width);
        canvas.height = Math.floor(viewport.height);
        canvas.style.width = `${zoom * 100}%`;
        canvas.className = "block max-w-none rounded-sm bg-white shadow-md ring-1 ring-black/10";
        canvas.setAttribute("role", "img");
        canvas.setAttribute("aria-label", `${report.current.label}, page ${number} of ${document_.numPages}`);
        await page.render({ canvas, viewport }).promise;
        if (!active) return;
        drawn.push(canvas);
        // The first page replaces the old ones at once; the rest follow as they are ready.
        if (number === 1) pages.current?.replaceChildren(canvas);
        else pages.current?.append(canvas);
      }
    }
    return () => { active = false; clearTimeout(timer); release(); };
  }, [file, width, zoom]);

  return <div ref={box} className="w-full"><div ref={pages} className="space-y-4" /></div>;
}
