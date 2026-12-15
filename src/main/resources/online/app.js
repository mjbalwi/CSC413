"use strict";

const el = (id) => document.getElementById(id);
const apiBase = (window.CHESS_API_BASE || "").replace(/\/+$/, "");
const names = { p: "pawn", n: "knight", b: "bishop", r: "rook", q: "queen", k: "king" };
const glyphs = { p: "\u265f", n: "\u265e", b: "\u265d", r: "\u265c", q: "\u265b", k: "\u265a" };
let session = null;
let state = null;
let selected = null;
let busy = false;
let squares = [];
let promotionPosition = null;

function notice(id, text) {
  el(id).textContent = text;
  el(id).hidden = !text;
}

async function request(path, fields, authenticated = true) {
  const headers = {};
  if (authenticated && session) headers.Authorization = "Bearer " + session.token;
  const options = { headers, cache: "no-store", credentials: "omit", signal: AbortSignal.timeout(8000) };
  if (fields !== undefined) {
    options.method = "POST";
    options.body = new URLSearchParams(fields);
  }
  const response = await fetch(apiBase + path, options);
  const data = await response.json();
  if (!response.ok) throw new Error(data.error || "The request was rejected.");
  return data;
}

function roomPath(suffix = "") {
  return "/api/rooms/" + state.room + suffix;
}

function setBusy(value) {
  busy = value;
  el("create").disabled = value;
  el("join").disabled = value;
  if (state) render();
}

async function enterRoom(joining) {
  if (busy || session) return;
  notice("notice", "");
  setBusy(true);
  try {
    const code = el("room-code").value.trim().toUpperCase();
    const data = joining
      ? await request("/api/rooms/" + code + "/join", {}, false)
      : await request("/api/rooms", { variant: el("random-changes").checked ? "random-change" : "standard" }, false);
    session = { token: data.token };
    state = data.state;
    createBoard();
    el("lobby").hidden = true;
    el("game").hidden = false;
    render();
    setTimeout(poll, 750);
  } catch (error) {
    notice("notice", error.message);
  } finally {
    setBusy(false);
  }
}

async function poll() {
  if (!session) return;
  try {
    applyState(await request(roomPath()));
    notice("connection", "");
  } catch (error) {
    notice("connection", "Unable to reach the game server. " + error.message);
  } finally {
    setTimeout(poll, 750);
  }
}

function applyState(next) {
  if (state && next.version < state.version) return;
  if (!state || next.positionVersion !== state.positionVersion) {
    selected = null;
    promotionPosition = null;
    if (el("promotion").open) el("promotion").close();
  }
  state = next;
  render();
}

async function action(suffix, fields) {
  if (busy) return;
  notice("notice", "");
  setBusy(true);
  try {
    applyState(await request(roomPath(suffix), fields));
    selected = null;
  } catch (error) {
    notice("notice", error.message);
    try { applyState(await request(roomPath())); } catch (_) { /* Polling displays connection errors. */ }
  } finally {
    setBusy(false);
  }
}

function createBoard() {
  el("board").replaceChildren();
  squares = [];
  const flipped = state.you === "BLACK";
  for (let row = 0; row < 8; row++) {
    for (let column = 0; column < 8; column++) {
      const rank = flipped ? row : 7 - row;
      const file = flipped ? 7 - column : column;
      const position = String.fromCharCode(97 + file) + (rank + 1);
      const button = document.createElement("button");
      button.type = "button";
      button.className = "square " + ((rank + file) % 2 === 0 ? "dark" : "light");
      button.dataset.square = position;
      const glyph = document.createElement("span");
      glyph.className = "glyph";
      glyph.setAttribute("aria-hidden", "true");
      button.append(glyph);
      if (row === 7) coordinate(button, position[0], "file-label");
      if (column === 0) coordinate(button, position[1], "rank-label");
      button.addEventListener("click", () => handleSquare(position));
      el("board").append(button);
      squares.push({ button, glyph, index: rank * 8 + file, position });
    }
  }
}

function coordinate(button, text, className) {
  const label = document.createElement("small");
  label.className = "coordinate " + className;
  label.textContent = text;
  label.setAttribute("aria-hidden", "true");
  button.append(label);
}

function terminal() {
  return state.status === "CHECKMATE" || state.status === "STALEMATE";
}

function render() {
  el("active-code").textContent = state.room;
  el("seat").textContent = "You are " + title(state.you);
  el("game-mode").textContent = state.randomChanges ? "MUTUAL RANDOM CHANGE" : "STANDARD CHESS";
  el("room-help").textContent = state.ready ? "Both players have joined." : "Share this code. Waiting for Black to join.";
  el("turn").textContent = !state.ready ? "Waiting for your opponent"
    : state.status === "CHECKMATE" ? "Checkmate - " + title(state.turn === "WHITE" ? "BLACK" : "WHITE") + " wins"
    : state.status === "STALEMATE" ? "Stalemate - draw"
    : (state.you === state.turn ? "Your turn" : title(state.turn) + " to move") + (state.status === "CHECK" ? " - Check!" : "");
  el("game-message").textContent = selected ? "Selected " + selected + ". Blue squares are legal destinations." : state.message || "Select a piece, then its destination.";
  renderBoard();
  renderProposal();
  el("empty-history").hidden = state.history.length > 0;
  el("history").replaceChildren(...state.history.map((move) => {
    const item = document.createElement("li");
    item.textContent = move;
    return item;
  }));
}

function renderBoard() {
  const destinations = new Set(state.legalMoves.filter((move) => move.startsWith(selected || "!")).map((move) => move.slice(2, 4)));
  for (const square of squares) {
    const piece = state.board[square.index];
    const white = piece !== "." && piece === piece.toUpperCase();
    square.glyph.textContent = glyphs[piece.toLowerCase()] || "";
    square.glyph.className = "glyph " + (white ? "white" : "black");
    square.button.classList.toggle("selected", square.position === selected);
    square.button.classList.toggle("legal", destinations.has(square.position));
    square.button.disabled = busy || !state.ready || terminal() || state.you !== state.turn;
    square.button.setAttribute("aria-pressed", String(square.position === selected));
    square.button.setAttribute("aria-label", piece === "." ? "Empty " + square.position
      : (white ? "White " : "Black ") + names[piece.toLowerCase()] + " on " + square.position);
  }
}

function renderProposal() {
  el("variant-controls").hidden = !state.randomChanges;
  const pending = state.proposal;
  const opponent = pending && pending.proposedBy !== state.you;
  el("propose").disabled = busy || !state.ready || terminal() || !!pending;
  el("answer-controls").hidden = !opponent;
  el("accept").disabled = busy || terminal();
  el("decline").disabled = busy || terminal();
  el("proposal-text").textContent = !pending ? "Propose a random change. Your opponent decides."
    : opponent ? "Your opponent proposes a random change. Accept or decline."
    : "You proposed a random change. Waiting for your opponent.";
  notice("announcement", state.announcement);
}

function handleSquare(position) {
  if (busy || !state.ready || terminal() || state.turn !== state.you) return;
  const index = (Number(position[1]) - 1) * 8 + position.charCodeAt(0) - 97;
  const piece = state.board[index];
  const own = piece !== "." && (piece === piece.toUpperCase()) === (state.you === "WHITE");
  if (selected === position) selected = null;
  else if (own) selected = position;
  else if (selected) {
    const move = selected + position;
    const candidates = state.legalMoves.filter((legal) => legal.startsWith(move));
    if (candidates.some((legal) => legal.length === 5)) {
      showPromotion(move, candidates);
      return;
    }
    action("/moves", { move, positionVersion: state.positionVersion });
    return;
  } else notice("notice", "Select one of your pieces first.");
  render();
}

function showPromotion(move, candidates) {
  promotionPosition = state.positionVersion;
  el("promotion-choices").replaceChildren(...candidates.map((candidate) => {
    const button = document.createElement("button");
    button.type = "button";
    button.textContent = title(names[candidate[4]]);
    button.addEventListener("click", () => {
      const expected = promotionPosition;
      el("promotion").close();
      if (expected === state.positionVersion) action("/moves", { move: candidate, positionVersion: expected });
    });
    return button;
  }));
  el("promotion").showModal();
}

function title(text) {
  return text[0].toUpperCase() + text.slice(1).toLowerCase();
}

el("create-form").addEventListener("submit", (event) => { event.preventDefault(); enterRoom(false); });
el("join-form").addEventListener("submit", (event) => { event.preventDefault(); enterRoom(true); });
el("propose").addEventListener("click", () => action("/proposals", { positionVersion: state.positionVersion }));
for (const decision of ["accept", "decline"]) {
  el(decision).addEventListener("click", () => {
    if (state.proposal) action("/answer", { id: state.proposal.id, decision });
  });
}
el("copy").addEventListener("click", async () => {
  try {
    await navigator.clipboard.writeText(state.room);
    notice("notice", "Room code copied.");
  } catch (_) {
    notice("notice", "Share this room code: " + state.room);
  }
});