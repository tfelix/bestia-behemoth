/**
 * The api-server's resources, as named in its OpenAPI document. `npm run gen:api` regenerates schema.d.ts from
 * a running api-server; these names keep the rest of the app off its generated paths.
 */
import type { components } from './schema';

type Schemas = components['schemas'];

export type MasterSummary = Schemas['MasterSummary'];
export type MasterSheet = Schemas['MasterSheet'];
export type Bestia = Schemas['Bestia'];
export type Activity = Schemas['Activity'];
export type Holder = Schemas['Holder'];
export type Slot = Schemas['Slot'];
export type PartyView = Schemas['PartyView'];
export type GuildView = Schemas['GuildView'];
export type Catalog = Schemas['Catalog'];
export type MapMeta = Schemas['MapMeta'];
export type Place = Schemas['Place'];
export type Service = Schemas['Service'];
export type MapMarker = Schemas['Marker'];
export type LayerTile = Schemas['TileLayers'];
export type Layers = Schemas['MapLayers'];
export type Region = Schemas['MapRegion'];
export type Regions = Schemas['MapRegions'];
export type PlaceDetail = Schemas['PlaceDetail'];
export type BestiaOrders = Schemas['BestiaOrders'];
export type OrderNumbers = Schemas['OrderNumbers'];
export type OrderCareItems = Schemas['OrderCareItems'];
export type OrderGatherFilter = Schemas['OrderGatherFilter'];
export type OrderRoute = Schemas['OrderRoute'];
export type OrderRuleLine = Schemas['OrderRuleLine'];
export type OrderSheet = Schemas['OrderSheet'];
export type OrderPreset = Schemas['OrderPreset'];
export type Workshop = Schemas['Workshop'];
export type DiaryEntry = Schemas['DiaryEntry'];
export type AwayReport = Schemas['AwayReport'];
export type BestiaReport = Schemas['BestiaReport'];
export type BestiaPlaces = Schemas['BestiaPlaces'];
export type BestiaPlace = Schemas['BestiaPlace'];
export type AreaWrite = Schemas['AreaWrite'];
export type ChestWrite = Schemas['ChestWrite'];
export type StationView = Schemas['StationView'];
export type DeviceProgress = Schemas['DeviceProgress'];
export type QueueOrder = Schemas['QueueOrder'];
export type WorkerOrder = Schemas['WorkerOrder'];
export type PresetWrite = Schemas['PresetWrite'];
export type ChatOrder = Schemas['ChatOrder'];
export type WhisperOrder = Schemas['WhisperOrder'];
export type Letter = Schemas['Letter'];
export type LetterOrder = Schemas['LetterOrder'];
export type Board = Schemas['Board'];
export type Commission = Schemas['Commission'];
export type CommissionOrder = Schemas['CommissionOrder'];
export type Parcel = Schemas['Parcel'];
export type Mailbox = Schemas['Mailbox'];
export type CollectOrder = Schemas['CollectOrder'];
export type SendOrder = Schemas['SendOrder'];
export type AuctionHouseView = Schemas['AuctionHouseView'];
export type AuctionListing = Schemas['AuctionListing'];
export type AuctionOrder = Schemas['AuctionOrder'];
export type Preferences = Schemas['Preferences'];
export type CompendiumEntry = Schemas['CompendiumEntry'];
export type Position = Schemas['Position'];
export type Journey = Schemas['Journey'];
export type JourneyOrder = Schemas['JourneyOrder'];
export type Theodolite = Schemas['Theodolite'];
export type SurveyOrder = Schemas['SurveyOrder'];
export type SurveyGame = Schemas['SurveyGame'];
export type SurveyStops = Schemas['SurveyStops'];
export type SurveyResult = Schemas['SurveyResult'];
export type WorldState = Schemas['WorldState'];
export type CurrentWorld = Schemas['CurrentWorld'];
export type LastWorld = Schemas['LastWorld'];
export type CovenantWatch = Schemas['CovenantWatch'];
export type CovenantBar = Schemas['CovenantBar'];
export type Recap = Schemas['Recap'];
export type Fact = Schemas['Fact'];
export type GameDay = Schemas['GameDay'];
export type WorldRecords = Schemas['WorldRecords'];
export type GameLogPage = Schemas['GameLogPage'];
export type GameLogRow = GameLogPage['rows'][number];

export const JOBS = ['GUARD', 'GATHER', 'CRAFT', 'TEND', 'MINE', 'BUILD', 'TRANSPORT', 'COURIER', 'FOLLOW', 'REST'] as const;
export type Job = (typeof JOBS)[number];

/** From careful to brave, in the order the slider shows them. */
export const COURAGE = ['TIMID', 'CAREFUL', 'STEADY', 'BOLD', 'BRAVE'] as const;
export type Courage = (typeof COURAGE)[number];
export type GmAccess = Schemas['GmAccess'];
export type BugReportPage = Schemas['BugReportPage'];
export type BugReportSummary = Schemas['BugReportSummary'];
export type BugReportDetail = Schemas['BugReportDetail'];
