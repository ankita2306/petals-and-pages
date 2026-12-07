"use strict";

const $ = (selector) => document.querySelector(selector);
const money = (paise) => new Intl.NumberFormat("en-IN", { style: "currency", currency: "INR", maximumFractionDigits: 2 }).format(paise / 100);
const escapeHtml = (value) => String(value ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
const state = { products: [], config: {}, session: {}, cart: [], kind: "ALL", register: false, adminTab: "products", adminProducts: [], orders: [] };
let toastTimer;
let checkoutKey;
let checkoutSignature;
let paymentScript;

function toast(message, error = false) {
  clearTimeout(toastTimer);
  $("#toast").textContent = message;
  $("#toast").classList.toggle("error", error);
  $("#toast").hidden = false;
  toastTimer = setTimeout(() => { $("#toast").hidden = true; }, error ? 12000 : 6000);
}
async function api(path, options = {}) {
  const headers = { ...options.headers };
  if (options.body && !(options.body instanceof URLSearchParams)) headers["Content-Type"] = "application/json";
  if (options.method && options.method !== "GET") headers[state.session.csrfHeader || "X-CSRF-TOKEN"] = state.session.csrfToken || "";
  const response = await fetch(`/api${path}`, { ...options, headers, credentials: "same-origin" });
  if (response.status === 204) return null;
  const type = response.headers.get("content-type") || "";
  const body = type.includes("json") ? await response.json() : null;
  if (!response.ok) throw new Error(body?.message || body?.detail || `Request failed (${response.status}). Please try again.`);
  return body;
}
async function run(button, action, errorTarget) {
  if (button) button.disabled = true;
  if (errorTarget) $(errorTarget).textContent = "";
  try { await action(); }
  catch (error) {
    if (errorTarget) $(errorTarget).textContent = error.message;
    toast(error.message, true);
  } finally { if (button) button.disabled = false; }
}
function saveCart() {
  try { localStorage.setItem("pp-cart", JSON.stringify(state.cart)); }
  catch { toast("Your browser could not save the bag. Keep this page open until checkout.", true); }
  $("#bag-count").textContent = state.cart.reduce((sum, item) => sum + item.quantity, 0);
}
function loadCart() {
  try {
    const stored = JSON.parse(localStorage.getItem("pp-cart") || "[]");
    if (!Array.isArray(stored) || stored.length > 20 || stored.some((item) =>
      !Number.isSafeInteger(item.productId) || !["BUY", "RENT"].includes(item.mode) ||
      !Number.isInteger(item.quantity) || item.quantity < 1 || item.quantity > 10 ||
      ![0, 7, 14, 30].includes(item.rentalDays))) throw new Error("Invalid saved bag");
    state.cart = stored;
  } catch { state.cart = []; toast("The saved bag could not be restored. Please add your items again.", true); }
  saveCart();
}
function productById(id) { return state.products.find((product) => product.id === Number(id)); }
function chooseKind(kind) {
  state.kind = kind;
  $("#genre").value = "";
  document.querySelectorAll("[data-kind]").forEach((button) => {
    const active = button.dataset.kind === kind;
    button.classList.toggle("active", active); button.setAttribute("aria-pressed", String(active));
  });
  renderProducts();
}
function renderProducts() {
  const search = $("#search").value.trim().toLowerCase();
  const genre = $("#genre").value;
  let products = state.products.filter((p) =>
    (state.kind === "ALL" || (state.kind === "FLOWERS" ? p.kind !== "BOOK" : p.kind === state.kind)) &&
    (!genre || p.genre === genre) &&
    `${p.title} ${p.author} ${p.genre}`.toLowerCase().includes(search));
  if ($("#sort").value === "price") products.sort((a, b) => a.pricePaise - b.pricePaise);
  if ($("#sort").value === "rent") products = products.filter((p) => p.rentalDailyPaise > 0 && p.rentalStock > 0);
  $("#catalogue-count").textContent = `${products.length} lovely ${products.length === 1 ? "find" : "finds"}${genre ? ` in ${genre}` : ""}`;
  $("#products").innerHTML = products.map((p) => {
    const colour = ["sage", "rose", "ochre", "lavender", "cream"].includes(p.colour) ? p.colour : "sage";
    const book = p.kind === "BOOK";
    return `<article class="product-card">
      <div class="product-art ${colour}${book ? "" : " flower-product"}" aria-hidden="true">
        <span class="product-badge">${escapeHtml(p.genre)}</span>
        ${book ? `<div class="book-cover"><span class="cover-publisher">THE READING COLLECTION</span><span class="cover-title">${escapeHtml(p.title)}</span><span class="cover-flower">*</span><span class="cover-author">${escapeHtml(p.author)}</span></div>` : '<img src="/art/flower.svg" alt="" width="115" height="190">'}
      </div>
      <h3>${escapeHtml(p.title)}</h3><p class="product-author">${escapeHtml(p.author)}</p>
      <p class="product-description">${escapeHtml(p.description)}</p>
      <div class="product-price">${money(p.pricePaise)}${p.rentalDailyPaise ? `<small>or borrow from ${money(p.rentalDailyPaise)}/day + deposit</small>` : "<small>Seasonal blooms, thoughtfully gathered</small>"}</div>
      <div class="product-actions"><button data-add="${p.id}" data-mode="BUY" ${p.stock < 1 ? "disabled" : ""} aria-label="Buy ${escapeHtml(p.title)}">${p.stock < 1 ? "Sold out" : book ? "Make it yours +" : "Add a little joy +"}</button>
      ${p.rentalDailyPaise ? `<button data-add="${p.id}" data-mode="RENT" ${p.rentalStock < 1 ? "disabled" : ""} aria-label="Rent ${escapeHtml(p.title)}">${p.rentalStock < 1 ? "All borrowed" : "Borrow it"}</button>` : ""}</div></article>`;
  }).join("") || '<p class="empty">Nothing on this shelf yet. Try another genre or search.</p>';
}
async function refreshCatalogue() {
  state.products = await api("/catalogue");
  const genre = $("#genre").value;
  $("#genre").innerHTML = '<option value="">All genres &amp; occasions</option>' +
    [...new Set(state.products.map((p) => p.genre))].sort().map((g) => `<option>${escapeHtml(g)}</option>`).join("");
  $("#genre").value = genre;
  renderProducts();
}
function addToCart(id, mode) {
  const product = productById(id);
  const existing = state.cart.find((item) => item.productId === Number(id) && item.mode === mode);
  const stock = mode === "RENT" ? product.rentalStock : product.stock;
  if ((existing?.quantity || 0) >= Math.min(stock, 10)) { toast("That's all the available stock for this item.", true); return; }
  if (existing) existing.quantity += 1;
  else {
    if (state.cart.length >= 20) { toast("Your bag can contain up to 20 different items.", true); return; }
    state.cart.push({ productId: Number(id), mode, quantity: 1, rentalDays: mode === "RENT" ? 7 : 0 });
  }
  saveCart(); toast(`${product.title} is in your bag.`);
}
function renderCart() {
  $("#cart-items").innerHTML = state.cart.map((item, index) => {
    const product = productById(item.productId);
    return `<div class="cart-line"><div><h3>${escapeHtml(product?.title || "Unavailable item")}</h3><p>${item.mode === "RENT" ? "Borrow & return in store" : "Keep or gift"}${product ? "" : " - remove this item to continue"}</p><button class="text-button" type="button" data-remove="${index}">Remove</button></div><div class="cart-controls"><label>Quantity<input type="number" min="1" max="10" value="${item.quantity}" data-quantity="${index}" aria-label="Quantity for ${escapeHtml(product?.title)}"></label>${item.mode === "RENT" ? `<label>Borrow for<select data-rental-days="${index}">${[7, 14, 30].map((days) => `<option value="${days}" ${days === item.rentalDays ? "selected" : ""}>${days} days</option>`).join("")}</select></label>` : ""}</div></div>`;
  }).join("") || '<p class="empty">Your bag is waiting for its first lovely thing.</p>';
  $("#checkout-form").hidden = state.cart.length === 0;
  renderTotals();
}
function renderTotals() {
  let subtotal = 0, deposit = 0;
  for (const item of state.cart) {
    const product = productById(item.productId);
    if (!product) continue;
    subtotal += (item.mode === "RENT" ? product.rentalDailyPaise * item.rentalDays : product.pricePaise) * item.quantity;
    if (item.mode === "RENT") deposit += state.config.rentalDepositPaise * item.quantity;
  }
  const delivery = $("#fulfilment").value === "DELIVERY";
  const shipping = delivery ? state.config.shippingPaise : 0;
  $("#address-fields").hidden = !delivery;
  $("#address-fields").querySelectorAll("input").forEach((input) => { input.required = delivery; input.disabled = !delivery; });
  $("#cart-totals").innerHTML = `<div class="totals-row"><span>Books &amp; blooms</span><span>${money(subtotal)}</span></div>${deposit ? `<div class="totals-row"><span>Refundable rental deposit</span><span>${money(deposit)}</span></div>` : ""}<div class="totals-row"><span>${delivery ? "Delivery" : "Store pickup"}</span><span>${money(shipping)}</span></div><div class="totals-row total"><span>Estimated total</span><span>${money(subtotal + deposit + shipping)}</span></div>`;
  $("#checkout-error").textContent = state.config.paymentsEnabled ? "" : "Online checkout is not enabled yet. You can browse and reserve a reading seat; no payment will be taken.";
}
async function refreshSession() {
  state.session = await api("/session");
  $("#account-button").textContent = state.session.user ? "My corner" : "Sign in";
  $("#admin-button").hidden = !state.session.user?.admin;
}
function openAuth() {
  $("#auth-error").textContent = "";
  $("#auth-dialog").showModal();
}
function setAuthMode(register) {
  state.register = register;
  $("#auth-title").innerHTML = register ? "Make yourself <em>at home.</em>" : "Welcome <em>back.</em>";
  $("#name-label").hidden = !register;
  $("#auth-form").elements.name.required = register;
  $("#auth-form").elements.password.minLength = register ? 12 : 1;
  $("#auth-form").elements.password.autocomplete = register ? "new-password" : "current-password";
  $("#auth-form button[type=submit]").textContent = register ? "Create your account" : "Sign in";
  $("#auth-toggle").textContent = register ? "Already at home here? Sign in" : "New here? Make yourself at home";
}
async function loadPaymentScript() {
  if (window.Razorpay) return;
  if (!paymentScript) paymentScript = new Promise((resolve, reject) => {
    const script = document.createElement("script"); script.src = "https://checkout.razorpay.com/v1/checkout.js";
    script.onload = resolve;
    script.onerror = () => { paymentScript = null; script.remove(); reject(new Error("Secure payment could not load. Your order is available in My corner.")); };
    document.head.append(script);
  });
  await paymentScript;
}
async function pay(order) {
  if (order.state !== "PENDING_PAYMENT" || new Date(order.expiresAt) <= new Date()) {
    throw new Error("This order is no longer payable. Check My corner before starting again.");
  }
  await loadPaymentScript();
  $("#cart-dialog").close();
  const checkout = new window.Razorpay({
    key: state.config.paymentKey, order_id: order.providerOrderId, amount: order.totalPaise,
    currency: "INR", name: "Petals & Pages", description: `Order ${order.id.substring(0, 8)}`,
    prefill: { name: order.customerName, email: order.email, contact: order.phone },
    theme: { color: "#234c3d" },
    handler: (result) => run(null, async () => {
      const verified = await api(`/orders/${order.id}/payment`, { method: "POST", body: JSON.stringify({
        paymentId: result.razorpay_payment_id, providerOrderId: result.razorpay_order_id, signature: result.razorpay_signature
      }) });
      if (verified.state === "PAYMENT_REVIEW") toast("Payment received after the reservation closed. The store must review it; don't pay again.", true);
      else { state.cart = []; saveCart(); checkoutKey = null; toast("Payment confirmed. Your lovely things are on their way to being ready."); }
      await refreshCatalogue(); await showAccount();
    }),
    modal: { ondismiss: () => toast("Payment not completed here. Resume or cancel your reserved order in My corner; do not pay twice.") }
  });
  checkout.on("payment.failed", () => toast("Payment failed. Check My corner and your bank status before retrying.", true));
  checkout.open();
}
async function loadSlots() {
  const day = $("#booking-day").value;
  if (!day) return;
  const slots = await api(`/slots?day=${encodeURIComponent(day)}`);
  $("#booking-hour").innerHTML = '<option value="">Choose your hour</option>' +
    slots.map((slot) => `<option value="${slot.hour}" ${slot.available < Number($("#booking-seats").value) ? "disabled" : ""}>${slot.hour}:00 - ${slot.hour + 1}:00 (${slot.available} seats left)</option>`).join("");
  if (!slots.length) $("#booking-hour").innerHTML = '<option value="">No future slots for this date</option>';
}
function orderCard(order, admin = false) {
  const id = escapeHtml(order.id);
  let actions = "";
  if (!admin && order.state === "PENDING_PAYMENT") actions = `<button class="outline-button" data-resume="${id}">Resume payment</button><button class="outline-button" data-cancel-order="${id}">Cancel reservation</button>`;
  if (admin) {
    const next = { PAID: "PACKING", READY: "COMPLETED", SHIPPED: "COMPLETED" }[order.state];
    if (next) actions += `<button class="outline-button" data-transition="${id}" data-next="${next}">Mark ${next.toLowerCase()}</button>`;
    if (order.state === "PACKING") {
      if (order.fulfilment === "PICKUP") actions += `<button class="outline-button" data-transition="${id}" data-next="READY">Ready for collection</button>`;
      else if (order.deliveryKind === "LOCAL") actions += `<button class="outline-button" data-order-action="local-dispatch" data-order-id="${id}">Hand to store delivery runner</button>`;
      else if (order.shipmentId) actions += `<button class="outline-button" data-transition="${id}" data-next="SHIPPED">Confirm carrier collected parcel</button>`;
      else if (order.shippingStatus === "NOT_REQUESTED") actions += `<button class="outline-button" data-order-action="shipment" data-order-id="${id}">Create Shiprocket shipment</button>`;
    }
    if (order.state === "COMPLETED" && order.depositPaise > 0 && !order.rentalsReturned) actions += `<button class="outline-button" data-order-action="return" data-order-id="${id}">Confirm all rental books returned</button>`;
    if (order.rentalsReturned && !order.depositRefundId) actions += `<button class="outline-button" data-order-action="refund-deposit" data-order-id="${id}">Refund full deposit</button>`;
    if (["PAID", "PACKING", "READY", "SHIPPED", "COMPLETED"].includes(order.state)) actions += `<button class="outline-button" data-order-action="notifications" data-order-id="${id}">Send unconfigured / unsent updates</button>`;
  }
  return `<article class="order-card"><h3>Order ${escapeHtml(order.id.substring(0, 8))} <small>${money(order.totalPaise)}</small></h3><span class="state">${escapeHtml(order.state.replaceAll("_", " "))}</span><p>${escapeHtml(order.customerName)} &middot; ${escapeHtml(order.fulfilment)}${order.deliveryKind === "LOCAL" ? " (store runner)" : ""} &middot; ${new Date(order.createdAt).toLocaleDateString("en-IN")}</p><ul>${order.items.map((item) => `<li>${item.quantity} &times; ${escapeHtml(item.title)} (${item.mode === "RENT" ? `${item.rentalDays}-day rental${item.dueDate ? `, due ${escapeHtml(item.dueDate)}` : ", starts at collection"}` : "purchase"})</li>`).join("")}</ul>${order.depositPaise ? `<p>Rental deposit: ${money(order.depositPaise)} &middot; ${order.rentalsReturned ? "Books returned" : "Return books in store"}${order.depositRefundId ? ` &middot; Refund request: ${escapeHtml(order.depositRefundId)} (check provider for settlement)` : ""}</p>` : ""}${order.fulfilment === "DELIVERY" ? `<p class="order-address">${escapeHtml(order.address)}, ${escapeHtml(order.city)}, ${escapeHtml(order.region)} ${escapeHtml(order.pincode)}</p>` : ""}${order.giftMessage ? `<p>Gift note: ${escapeHtml(order.giftMessage)}</p>` : ""}${admin ? `<p>${escapeHtml(order.email)} &middot; ${escapeHtml(order.phone)}</p><p class="integration-state">Email: ${escapeHtml(order.emailStatus)} / SMS: ${escapeHtml(order.smsStatus)} / Delivery: ${escapeHtml(order.shippingStatus)}${order.shipmentId ? ` / Shipment: ${escapeHtml(order.shipmentId)}` : ""}</p>` : ""}${order.state === "PAYMENT_REVIEW" ? '<p class="form-error">Payment needs store review. Please do not pay again.</p>' : ""}<div class="actions">${actions}</div></article>`;
}
function bookingRows(bookings, admin = false) {
  return bookings.map((booking) => `<div class="booking-row"><div><strong>${escapeHtml(booking.day)}, ${booking.hour}:00 IST</strong><br>${booking.seats} reader${booking.seats === 1 ? "" : "s"}${admin ? ` &middot; ${escapeHtml(booking.customerName)}` : ""}${booking.cancelled ? " &middot; Cancelled" : ""}</div>${!admin && !booking.cancelled && new Date(`${booking.day}T${String(booking.hour).padStart(2, "0")}:00:00+05:30`) > new Date() ? `<button class="outline-button" data-cancel-booking="${escapeHtml(booking.id)}">Cancel booking</button>` : ""}</div>`).join("") || '<p class="empty">No reading afternoons booked yet.</p>';
}
async function showAccount() {
  if (!state.session.user) { openAuth(); return; }
  const [orders, bookings] = await Promise.all([api("/orders"), api("/bookings")]);
  state.orders = orders;
  $("#account-content").innerHTML = `<h3>Your orders</h3>${orders.map((order) => orderCard(order)).join("") || '<p class="empty">Your first order will appear here.</p>'}<h3>Your reading room</h3>${bookingRows(bookings)}`;
  $("#account-section").hidden = false;
  $("#account-section").scrollIntoView();
}
async function showAdmin() {
  if (!state.session.user?.admin) throw new Error("Store owner access is required.");
  $("#admin-section").hidden = false;
  document.querySelectorAll("[data-admin-tab]").forEach((button) => button.classList.toggle("active", button.dataset.adminTab === state.adminTab));
  if (state.adminTab === "products") {
    state.adminProducts = await api("/admin/products");
    $("#admin-content").innerHTML = `<div class="admin-table-wrap"><table class="admin-table"><thead><tr><th>Product</th><th>Type</th><th>Price</th><th>Sale stock</th><th>Rental stock</th><th>Status</th><th>Edit</th></tr></thead><tbody>${state.adminProducts.map((p) => `<tr><td>${escapeHtml(p.title)}</td><td>${p.kind}</td><td>${money(p.pricePaise)}</td><td>${p.stock}</td><td>${p.rentalStock}</td><td>${p.active ? "Visible" : "Hidden"}</td><td><button data-edit="${p.id}">Edit</button></td></tr>`).join("")}</tbody></table></div>`;
  } else if (state.adminTab === "orders") {
    const orders = await api("/admin/orders");
    $("#admin-content").innerHTML = orders.map((order) => orderCard(order, true)).join("") || '<p class="empty">No orders yet.</p>';
  } else $("#admin-content").innerHTML = bookingRows(await api("/admin/bookings"), true);
}
function editProduct(id) {
  const form = $("#product-form"); form.reset(); $("#product-error").textContent = "";
  if (id) {
    const product = state.adminProducts.find((p) => p.id === Number(id));
    for (const key of ["id", "title", "author", "kind", "genre", "description", "stock", "rentalStock", "colour"]) form.elements[key].value = product[key] ?? "";
    form.elements.price.value = product.pricePaise / 100; form.elements.rent.value = product.rentalDailyPaise / 100;
    form.elements.active.checked = product.active;
  } else form.elements.id.value = "";
  $("#product-dialog").showModal();
}
function policy(type) {
  $("#policy-title").textContent = type === "privacy" ? "Privacy & care." : "Delivery & rentals.";
  $("#policy-content").innerHTML = type === "privacy" ?
    "<p>We use your name, email, phone and delivery address to manage your account, bookings and orders. Passwords are stored as hashes, not readable text. Your bag is saved in this browser; your session uses an essential, HTTP-only cookie.</p><p>Payment details are handled by Razorpay, not stored by this shop. Delivery details are shared with Shiprocket for courier orders. Order communications may be sent through Resend and Twilio when configured. There are no advertising trackers.</p><p>Ask the store owner about access, correction or deletion of your account data. Statutory order records may need to be retained. Before public launch, the owner must publish a real support contact, legal business details and a retention schedule.</p>" :
    "<p>Books can be purchased for pickup or courier delivery across serviceable Indian pincodes. Courier availability is checked at checkout. Fresh flowers are collected in Gurugram or delivered by the store's local runner where enabled, never sent through a regular long-distance book parcel.</p><p>Rent books for 7, 14 or 30 days. Collect and return them at the store. A refundable deposit is collected per copy; the rental period starts when collection is recorded. After all rented books are returned and checked, the owner can request the deposit refund to your original payment method.</p><p>Unpaid reservations expire after 15 minutes. A captured payment after expiry is flagged for store review, not silently fulfilled. Paid cancellations, missing or damaged items, late returns and other refund requests need store assistance. Online automated paid-order cancellation is not available.</p><p>Flowers are seasonal. Confirm exact varieties, timing and substitutions with the store. Before launch, the owner must publish approved shipping timelines, cancellation windows, late/damage rules, refund timelines and customer support details. Preview prices are illustrative.</p>";
  $("#policy-dialog").showModal();
}

document.addEventListener("click", (event) => {
  const target = event.target.closest("button, a");
  if (!target) return;
  if (target.dataset.close) $("#" + target.dataset.close).close();
  if (target.dataset.kind) chooseKind(target.dataset.kind);
  if (target.dataset.browse) chooseKind(target.dataset.browse);
  if (target.dataset.mood) {
    chooseKind("BOOK"); $("#search").value = ""; $("#sort").value = "curated";
    $("#genre").value = target.dataset.mood; renderProducts(); $("#catalogue").scrollIntoView();
    toast(`Suggestions from our ${target.dataset.mood.toLowerCase()} shelf.`);
  }
  if (target.dataset.add) addToCart(target.dataset.add, target.dataset.mode);
  if (target.dataset.remove !== undefined) { state.cart.splice(Number(target.dataset.remove), 1); saveCart(); renderCart(); }
  if (target.dataset.policy) policy(target.dataset.policy);
  if (target.dataset.adminTab) { state.adminTab = target.dataset.adminTab; run(target, showAdmin); }
  if (target.dataset.edit) editProduct(target.dataset.edit);
  if (target.dataset.resume) run(target, () => pay(state.orders.find((order) => order.id === target.dataset.resume)));
  if (target.dataset.cancelOrder) run(target, async () => {
    await api(`/orders/${target.dataset.cancelOrder}/cancel`, { method: "POST" }); await showAccount(); await refreshCatalogue();
  });
  if (target.dataset.cancelBooking) run(target, async () => {
    await api(`/bookings/${target.dataset.cancelBooking}/cancel`, { method: "POST" }); await showAccount(); await loadSlots();
  });
  if (target.dataset.transition) run(target, async () => {
    await api(`/admin/orders/${target.dataset.transition}/state`, { method: "POST", body: JSON.stringify({ state: target.dataset.next }) }); await showAdmin();
  });
  if (target.dataset.orderAction && window.confirm("Confirm: " + target.textContent.trim() + "?")) run(target, async () => {
    await api(`/admin/orders/${target.dataset.orderId}/${target.dataset.orderAction}`, { method: "POST" });
    await showAdmin(); await refreshCatalogue();
  });
});
$("#cart-items").addEventListener("change", (event) => {
  const input = event.target;
  if (input.dataset.quantity !== undefined) {
    const value = Number(input.value);
    if (!Number.isInteger(value) || value < 1 || value > 10) { toast("Choose a quantity from 1 to 10.", true); renderCart(); return; }
    state.cart[Number(input.dataset.quantity)].quantity = value;
  }
  if (input.dataset.rentalDays !== undefined) state.cart[Number(input.dataset.rentalDays)].rentalDays = Number(input.value);
  saveCart(); renderTotals();
});
$("#search").addEventListener("input", renderProducts);
$("#genre").addEventListener("change", renderProducts);
$("#sort").addEventListener("change", renderProducts);
$("#fulfilment").addEventListener("change", renderTotals);
$("#cart-button").addEventListener("click", () => { renderCart(); $("#cart-dialog").showModal(); });
$("#account-button").addEventListener("click", (event) => run(event.currentTarget, showAccount));
$("#admin-button").addEventListener("click", (event) => run(event.currentTarget, async () => { await showAdmin(); $("#admin-section").scrollIntoView(); }));
$("#auth-toggle").addEventListener("click", () => setAuthMode(!state.register));
$("#new-product").addEventListener("click", () => editProduct());
$("#booking-day").addEventListener("change", () => run(null, loadSlots));
$("#booking-seats").addEventListener("change", () => run(null, loadSlots));
$("#logout-button").addEventListener("click", (event) => run(event.currentTarget, async () => {
  await api("/logout", { method: "POST" }); await refreshSession();
  $("#account-section").hidden = true; $("#admin-section").hidden = true;
  $("#account-content").replaceChildren(); $("#admin-content").replaceChildren();
  $("#checkout-form").reset(); state.orders = []; state.adminProducts = [];
  toast("Signed out. See you around the shelves.");
}));
$("#auth-form").addEventListener("submit", (event) => {
  event.preventDefault();
  run(event.submitter, async () => {
    const form = new FormData(event.target);
    const email = String(form.get("email")).trim().toLowerCase(), password = String(form.get("password"));
    if (state.register) await api("/register", { method: "POST", body: JSON.stringify({ name: form.get("name"), email, password }) });
    await api("/login", { method: "POST", body: new URLSearchParams({ username: email, password }) });
    await refreshSession(); event.target.reset(); $("#auth-dialog").close();
    toast(`Welcome, ${state.session.user.name}.`);
  }, "#auth-error");
});
$("#booking-form").addEventListener("submit", (event) => {
  event.preventDefault();
  if (!state.session.user) { openAuth(); return; }
  run(event.submitter, async () => {
    const form = new FormData(event.target);
    await api("/bookings", { method: "POST", body: JSON.stringify({ day: form.get("day"), hour: Number(form.get("hour")), seats: Number(form.get("seats")) }) });
    toast("Your reading corner is reserved. Find it in My corner."); await loadSlots();
  });
});
$("#checkout-form").addEventListener("submit", (event) => {
  event.preventDefault();
  if (!state.session.user) { $("#cart-dialog").close(); openAuth(); return; }
  run(event.submitter, async () => {
    if (!state.config.paymentsEnabled) throw new Error("Online checkout is not enabled. No payment has been taken.");
    if (state.cart.some((item) => !productById(item.productId))) throw new Error("Remove unavailable items before checkout.");
    const form = Object.fromEntries(new FormData(event.target));
    delete form[""];
    const signature = JSON.stringify({ items: state.cart, ...form, email: state.session.user.email });
    if (!checkoutKey || checkoutSignature !== signature) { checkoutKey = crypto.randomUUID(); checkoutSignature = signature; }
    const order = await api("/orders", { method: "POST", body: JSON.stringify({ ...form, checkoutKey, items: state.cart }) });
    await pay(order);
  }, "#checkout-error");
});
$("#product-form").addEventListener("submit", (event) => {
  event.preventDefault();
  run(event.submitter, async () => {
    const data = Object.fromEntries(new FormData(event.target)), id = data.id;
    const body = { version: id ? state.adminProducts.find((p) => p.id === Number(id)).version : 0,
      title: data.title, author: data.author, kind: data.kind, genre: data.genre,
      description: data.description, pricePaise: Math.round(Number(data.price) * 100),
      rentalDailyPaise: Math.round(Number(data.rent) * 100), stock: Number(data.stock),
      rentalStock: Number(data.rentalStock), active: event.target.elements.active.checked, colour: data.colour };
    await api(`/admin/products${id ? `/${id}` : ""}`, { method: id ? "PUT" : "POST", body: JSON.stringify(body) });
    $("#product-dialog").close(); await showAdmin(); await refreshCatalogue(); toast("The shelf is updated.");
  }, "#product-error");
});
async function init() {
  $("#year").textContent = new Date().getFullYear();
  const [config] = await Promise.all([api("/config"), refreshSession()]);
  state.config = config; $("#store-address").textContent = config.address;
  $("#demo-notice").hidden = !config.demo;
  const today = new Date().toLocaleDateString("en-CA", { timeZone: "Asia/Kolkata" });
  const maxDay = new Date(`${today}T00:00:00+05:30`); maxDay.setUTCDate(maxDay.getUTCDate() + 30);
  $("#booking-day").min = today; $("#booking-day").value = today;
  $("#booking-day").max = maxDay.toLocaleDateString("en-CA", { timeZone: "Asia/Kolkata" });
  await refreshCatalogue(); loadCart(); await loadSlots();
}
run(null, init);
