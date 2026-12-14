import { post } from "./api";
type Order = {
  key: string;
  order_id: string;
  amount: number;
  currency: string;
};
type CheckoutInstance = {
  open: () => void;
  on: (event: string, listener: () => void) => void;
};
declare global {
  interface Window {
    Razorpay?: new (options: object) => CheckoutInstance;
  }
}
let loading: Promise<void> | undefined;
function loadCheckout() {
  if (window.Razorpay) return Promise.resolve();
  if (!loading)
    loading = new Promise<void>((resolve, reject) => {
      const script = document.createElement("script");
      script.src = "https://checkout.razorpay.com/v1/checkout.js";
      script.async = true;
      script.onload = () => resolve();
      script.onerror = () => {
        script.remove();
        loading = undefined;
        reject(new Error("Payment checkout could not load."));
      };
      document.head.appendChild(script);
    });
  return loading;
}
export async function checkout(policy: string) {
  const order: Order = await post("/policies/" + policy + "/payment-order");
  await loadCheckout();
  if (!window.Razorpay) throw new Error("Payment checkout is unavailable.");
  return new Promise<string>((resolve, reject) => {
    const gateway = new window.Razorpay!({
      ...order,
      name: "InsureAI",
      description: "Insurance premium",
      handler: () =>
        resolve(
          "Payment submitted. The policy updates after the gateway confirms capture.",
        ),
      modal: { ondismiss: () => resolve("Checkout closed.") },
    });
    gateway.on("payment.failed", () =>
      reject(new Error("The gateway reported a failed payment.")),
    );
    gateway.open();
  });
}
