// Build-time capability switch; the backend remains the authority for delivery.
export const emailDeliveryAvailable = import.meta.env.VITE_EMAIL_DELIVERY_ENABLED !== 'false'
