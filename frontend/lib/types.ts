// TypeScript shapes of the backend JSON (mirrors the Java records in backend/.../*Dtos.java).

export type Role = "USER" | "ORGANIZER" | "ADMIN";
export type EventType = "CONCERT" | "CONFERENCE";
export type EventStatus = "DRAFT" | "PUBLISHED" | "CANCELLED";
export type OrderStatus = "PENDING" | "PAID" | "CANCELLED";

/** Spring Page serialized as { content, page: {...} }. */
export interface Page<T> {
  content: T[];
  page: { size: number; number: number; totalElements: number; totalPages: number };
}

export interface User {
  id: number;
  email: string;
  firstName: string;
  lastName: string;
  phone: string | null;
  birthDate: string | null;
  city: string | null;
  bio: string | null;
  profileImageUrl: string | null;
  registeredAt: string;
  enabled: boolean;
  roles: Role[];
}

export interface Category {
  id: number;
  name: string;
  description: string | null;
}

export interface Venue {
  id: number;
  name: string;
  address: string;
  city: string;
  country: string;
  latitude: number | null;
  longitude: number | null;
  capacity: number | null;
}

export interface ConvertedPrice {
  amount: number;
  currency: string;
  rate: number;
  rateDate: string;
}

export interface TicketType {
  id: number;
  name: string;
  price: number;
  quantityTotal: number;
  quantitySold: number;
  convertedPrice: ConvertedPrice | null;
}

export interface EventItem {
  id: number;
  type: EventType;
  title: string;
  description: string | null;
  startAt: string;
  endAt: string;
  status: EventStatus;
  basePrice: number;
  currency: string;
  venue: Venue;
  category: Category;
  organizer: { id: number; firstName: string; lastName: string };
  artist: string | null;
  genre: string | null;
  speakers: string | null;
  agenda: string | null;
  ticketTypes: TicketType[];
  averageRating: number | null;
  reviewCount: number;
  convertedPrice: ConvertedPrice | null;
}

export interface TrendingEvent {
  id: number;
  title: string;
  startAt: string;
  ticketsSold: number;
  averageRating: number | null;
}

export interface Weather {
  available: boolean;
  reason?: string;
  date?: string;
  tempMax?: number;
  tempMin?: number;
  precipitationProbability?: number;
  weatherDescription?: string;
  outdoorRisk?: boolean;
  source?: string;
}

export interface Review {
  id: number;
  eventId: number;
  rating: number;
  comment: string | null;
  createdAt: string;
  reviewer: string;
}

export interface Ticket {
  id: number;
  code: string;
  holderName: string;
  price: number;
  ticketTypeId: number;
  ticketTypeName: string;
  eventId: number;
  eventTitle: string;
  eventStartAt: string;
  orderId: number;
  orderStatus: OrderStatus;
}

export interface Order {
  id: number;
  status: OrderStatus;
  total: number;
  currency: string;
  createdAt: string;
  buyerName: string;
  tickets: Ticket[];
}

export interface EventRevenue {
  eventId: number;
  title: string;
  status: EventStatus;
  ticketsSold: number;
  revenue: number;
}

export interface OrganizerStats {
  organizerId: number;
  eventsCount: number;
  ticketsSold: number;
  revenue: number;
  events: EventRevenue[];
}

export interface EventStats {
  eventId: number;
  ticketsSold: number;
  revenue: number;
  ordersCount: number;
  averageRating: number | null;
  reviewCount: number;
  ticketTypes: { id: number; name: string; sold: number; total: number; sellThroughPercent: number }[];
}

export interface OrganizerRevenue {
  organizerId: number;
  firstName: string;
  lastName: string;
  ticketsSold: number;
  revenue: number;
}

export interface MonthSales {
  month: string;
  ticketsSold: number;
  revenue: number;
}

export interface CategoryStat {
  categoryId: number;
  name: string;
  publishedEvents: number;
  averageBasePrice: number;
}
