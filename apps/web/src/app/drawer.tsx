"use client";
import { type ReactNode, useEffect, useRef } from "react";

/**
 * 画面の左右の列。PC（lg 以上）ではいつも横に並び、スマホ・タブレットでは画面の外に隠しておいて、
 * open のときだけ上に重ねて引き出す（中身は 1 つなので、状態は引き継がれる）
 */
export default function Drawer({
  side,
  label,
  open,
  onClose,
  className,
  children,
}: {
  side: "left" | "right";
  label: string;
  open: boolean;
  onClose: () => void;
  className: string;
  children: ReactNode;
}) {
  const closeRef = useRef<HTMLButtonElement>(null);
  const onCloseRef = useRef(onClose);
  useEffect(() => {
    onCloseRef.current = onClose;
  });
  useEffect(() => {
    if (!open) return;
    closeRef.current?.focus({ preventScroll: true });
    const onKey = (e: KeyboardEvent) => e.key === "Escape" && onCloseRef.current();
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [open]);

  const place = side === "left" ? "left-0 border-r" : "right-0 border-l";
  const hidden = side === "left" ? "-translate-x-full" : "translate-x-full";
  return (
    <>
      {open && <div className="fixed inset-0 z-40 bg-black/50 lg:hidden" onClick={onClose} aria-hidden />}
      <aside
        aria-label={label}
        className={`fixed inset-y-0 z-50 flex w-80 max-w-[85vw] flex-col overflow-y-auto overscroll-contain border-gray-200 bg-white transition-[translate,visibility] duration-200 motion-reduce:transition-none lg:visible lg:static lg:z-auto lg:max-w-none lg:shrink-0 lg:translate-x-0 lg:shadow-none lg:transition-none ${place} ${
          open ? "visible translate-x-0 shadow-xl" : `invisible ${hidden}`
        } ${className}`}
      >
        <div className="flex w-full items-center justify-between lg:hidden">
          <span className="font-semibold">{label}</span>
          <button
            ref={closeRef}
            onClick={onClose}
            className="rounded-md border border-gray-300 px-4 py-2 text-sm"
            aria-label={`${label}を閉じる`}
          >
            ✕
          </button>
        </div>
        {children}
      </aside>
    </>
  );
}
