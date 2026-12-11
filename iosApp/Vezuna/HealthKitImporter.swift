import Foundation
import HealthKit
import VezunaShared

struct HealthSampleBatch: Equatable {
    var heartRate = 0
    var steps = 0
    var weight = 0
    var otherMetrics = 0
}

protocol HealthImporting {
    func authorizeReadOnly() async throws
    func importRecent() async throws -> HealthSampleBatch
}

/// Reads HealthKit statistics, not raw samples: `cumulativeSum` de-duplicates overlapping sources for steps, and
/// hourly min/avg/max keeps a year of heart rate small. Each sync re-reads a trailing window chosen by the shared
/// code and replaces it, so there is no anchor to advance; the "synced up to" time is stored together with the data.
/// Weight is sparse and read as individual samples. Values are validated on the Kotlin side.
final class HealthKitImporter: HealthImporting {
    private let store: HKHealthStore
    private var expected: VitalsSyncContext?
    private let requiresExpected: Bool
    private let requestLock = NSLock()
    private var invalidated = false

    typealias IngestBridge = (String, @escaping (String?) -> Void) -> Void
    private let ingest: IngestBridge
    private let encode: (Payload) throws -> String

    init(store: HKHealthStore = .init(), expected: VitalsSyncContext? = nil,
         encode: @escaping (Payload) throws -> String = { String(decoding: try JSONEncoder().encode($0), as: UTF8.self) },
         ingest: @escaping IngestBridge = { json, completion in
             IosRuntime.shared.ingestHealthBatch(batchJson: json) { completion($0?.localized()) }
         }) {
        self.ingest = ingest
        self.encode = encode
        self.store = store
        self.expected = expected
        self.requiresExpected = expected != nil
    }

    static var supported: Bool { HKHealthStore.isHealthDataAvailable() }

    static let readTypes: Set<HKObjectType> = {
        var types: [HKObjectType?] = [
            HKObjectType.quantityType(forIdentifier: .heartRate),
            HKObjectType.quantityType(forIdentifier: .stepCount),
            HKObjectType.quantityType(forIdentifier: .bodyMass),
            HKObjectType.quantityType(forIdentifier: .bloodPressureSystolic),
            HKObjectType.quantityType(forIdentifier: .bloodPressureDiastolic),
            HKObjectType.quantityType(forIdentifier: .oxygenSaturation),
            HKObjectType.categoryType(forIdentifier: .sleepAnalysis),
            HKObjectType.quantityType(forIdentifier: .restingHeartRate),
            HKObjectType.quantityType(forIdentifier: .bloodGlucose),
            HKObjectType.quantityType(forIdentifier: .bodyTemperature),
            HKObjectType.quantityType(forIdentifier: .respiratoryRate),
            HKObjectType.quantityType(forIdentifier: .activeEnergyBurned),
            HKObjectType.quantityType(forIdentifier: .distanceWalkingRunning),
            HKObjectType.quantityType(forIdentifier: .height),
            HKObjectType.quantityType(forIdentifier: .bodyFatPercentage),
            HKObjectType.quantityType(forIdentifier: .heartRateVariabilitySDNN),
            HKObjectType.quantityType(forIdentifier: .basalEnergyBurned),
            HKObjectType.quantityType(forIdentifier: .appleExerciseTime),
            HKObjectType.quantityType(forIdentifier: .vo2Max),
            HKObjectType.quantityType(forIdentifier: .flightsClimbed),
            HKObjectType.quantityType(forIdentifier: .dietaryWater),
            HKObjectType.quantityType(forIdentifier: .dietaryEnergyConsumed),
            HKObjectType.quantityType(forIdentifier: .leanBodyMass),
            HKObjectType.quantityType(forIdentifier: .basalBodyTemperature),
            HKObjectType.quantityType(forIdentifier: .walkingSpeed),
            HKObjectType.quantityType(forIdentifier: .runningSpeed),
            HKObjectType.quantityType(forIdentifier: .pushCount),
            HKObjectType.categoryType(forIdentifier: .mindfulSession),
            HKObjectType.categoryType(forIdentifier: .menstrualFlow)
        ]
        if #available(iOS 16.0, *) {
            types.append(HKObjectType.quantityType(forIdentifier: .runningPower))
        }
        if #available(iOS 17.0, *) {
            types.append(HKObjectType.quantityType(forIdentifier: .cyclingPower))
        }
        return Set(types.compactMap { $0 })
    }()

    func invalidate() {
        requestLock.withLock {
            invalidated = true
            expected = nil
        }
    }

    private func checkRequest() throws {
        try Task.checkCancellation()
        guard requestLock.withLock({ !invalidated }) else { throw CancellationError() }
    }

    func authorizeReadOnly() async throws {
        do {
            try checkRequest()
            guard !requiresExpected || requestLock.withLock({ expected != nil }) else { throw HealthImportError.unavailable }
            try await store.requestAuthorization(toShare: [], read: Self.readTypes)
            try checkRequest()
        } catch {
            if requiresExpected { invalidate() }
            throw error
        }
    }

    func importRecent() async throws -> HealthSampleBatch {
        try checkRequest()
        let captured = requestLock.withLock { () -> VitalsSyncContext? in
            let captured = expected
            expected = nil
            return captured
        }
        guard !requiresExpected || captured != nil else { throw HealthImportError.unavailable }
        let window = try await syncWindow(expected: captured)
        try checkRequest()
        let from = Date(timeIntervalSince1970: TimeInterval(window.replaceFrom))
        let weightsFrom = Date(timeIntervalSince1970: TimeInterval(window.weightsFrom))
        async let steps = dailySteps(from: from)
        async let heart = hourlyHeartRate(from: from)
        async let weights = weightSamples(from: weightsFrom)
        async let extra = additionalMetrics(from: from)
        let batch = Payload(profileId: window.profileId, generation: window.generation, zoneId: window.zoneId, replaceFromEpochSeconds: window.replaceFrom, steps: try await steps, heartRate: try await heart, weights: try await weights, metrics: await extra)
        try checkRequest()
        try await persist(batch)
        return HealthSampleBatch(heartRate: batch.heartRate.count, steps: batch.steps.count, weight: batch.weights.count, otherMetrics: batch.metrics.count)
    }

    struct Payload: Encodable {
        let profileId: String
        let generation: Int64
        let zoneId: String
        let replaceFromEpochSeconds: Int64
        let steps: [Steps]
        let heartRate: [Heart]
        let weights: [Weight]
        let metrics: [Metric]
    }
    struct Steps: Encodable { let dayStartEpochSeconds: Int64; let count: Double }
    struct Heart: Encodable { let startEpochSeconds: Int64; let min: Double; let avg: Double; let max: Double }
    struct Weight: Encodable { let recordId: String; let epochSeconds: Int64; let kg: Double }
    struct Metric: Encodable { let recordId: String; let kind: String; let epochSeconds: Int64; let value: Double }

    private func quantitySamples(_ identifier: HKQuantityTypeIdentifier, kind: String, unit: HKUnit, multiplier: Double = 1.0, from: Date) async -> [Metric] {
        guard let type = HKObjectType.quantityType(forIdentifier: identifier) else { return [] }
        return await withCheckedContinuation { continuation in
            let predicate = HKQuery.predicateForSamples(withStart: from, end: nil, options: [])
            let query = HKSampleQuery(sampleType: type, predicate: predicate, limit: 500, sortDescriptors: [NSSortDescriptor(key: HKSampleSortIdentifierEndDate, ascending: false)]) { _, samples, _ in
                let mapped = (samples as? [HKQuantitySample] ?? []).map { sample in
                    Metric(
                        recordId: sample.uuid.uuidString,
                        kind: kind,
                        epochSeconds: Int64(sample.endDate.timeIntervalSince1970),
                        value: sample.quantity.doubleValue(for: unit) * multiplier
                    )
                }
                continuation.resume(returning: mapped)
            }
            store.execute(query)
        }
    }

    private func sleepMetrics(from: Date) async -> [Metric] {
        guard let type = HKObjectType.categoryType(forIdentifier: .sleepAnalysis) else { return [] }
        return await withCheckedContinuation { continuation in
            let predicate = HKQuery.predicateForSamples(withStart: from, end: nil, options: [])
            let query = HKSampleQuery(sampleType: type, predicate: predicate, limit: 200, sortDescriptors: [NSSortDescriptor(key: HKSampleSortIdentifierEndDate, ascending: false)]) { _, samples, _ in
                let mapped = (samples as? [HKCategorySample] ?? []).compactMap { sample -> Metric? in
                    let hours = sample.endDate.timeIntervalSince(sample.startDate) / 3600.0
                    guard hours > 0.05 && hours <= 24.0 else { return nil }
                    return Metric(recordId: sample.uuid.uuidString, kind: "SLEEP_HOURS", epochSeconds: Int64(sample.endDate.timeIntervalSince1970), value: hours)
                }
                continuation.resume(returning: mapped)
            }
            store.execute(query)
        }
    }

    private func dailySumMetrics(_ identifier: HKQuantityTypeIdentifier, kind: String, unit: HKUnit, from: Date) async -> [Metric] {
        guard let type = HKObjectType.quantityType(forIdentifier: identifier),
              let result = try? await collection(type, options: .cumulativeSum, from: from, interval: DateComponents(day: 1)) else { return [] }
        var out: [Metric] = []
        result.enumerateStatistics(from: from, to: Date()) { statistics, _ in
            guard let sum = statistics.sumQuantity() else { return }
            let ts = Int64(statistics.startDate.timeIntervalSince1970)
            out.append(Metric(recordId: "\(kind.lowercased())-\(ts)", kind: kind, epochSeconds: ts, value: sum.doubleValue(for: unit)))
        }
        return out
    }

    private func categoryDurationMetrics(_ identifier: HKCategoryTypeIdentifier, kind: String, from: Date) async -> [Metric] {
        guard let type = HKObjectType.categoryType(forIdentifier: identifier) else { return [] }
        return await withCheckedContinuation { continuation in
            let predicate = HKQuery.predicateForSamples(withStart: from, end: nil, options: [])
            let query = HKSampleQuery(sampleType: type, predicate: predicate, limit: 200, sortDescriptors: [NSSortDescriptor(key: HKSampleSortIdentifierEndDate, ascending: false)]) { _, samples, _ in
                let mapped = (samples as? [HKCategorySample] ?? []).compactMap { sample -> Metric? in
                    let minutes = sample.endDate.timeIntervalSince(sample.startDate) / 60.0
                    guard minutes >= 0.1 && minutes <= 1440.0 else { return nil }
                    return Metric(recordId: sample.uuid.uuidString, kind: kind, epochSeconds: Int64(sample.endDate.timeIntervalSince1970), value: minutes)
                }
                continuation.resume(returning: mapped)
            }
            store.execute(query)
        }
    }

    private func menstrualFlowMetrics(from: Date) async -> [Metric] {
        guard let type = HKObjectType.categoryType(forIdentifier: .menstrualFlow) else { return [] }
        return await withCheckedContinuation { continuation in
            let predicate = HKQuery.predicateForSamples(withStart: from, end: nil, options: [])
            let query = HKSampleQuery(sampleType: type, predicate: predicate, limit: 200, sortDescriptors: [NSSortDescriptor(key: HKSampleSortIdentifierEndDate, ascending: false)]) { _, samples, _ in
                // Map HealthKit HKCategoryValueVaginalBleeding to the unified 1..3 scale (light=1, medium=2, heavy=3).
                let mapped = (samples as? [HKCategorySample] ?? []).compactMap { sample -> Metric? in
                    let normalized: Double?
                    switch sample.value {
                    case HKCategoryValueVaginalBleeding.light.rawValue: normalized = 1.0
                    case HKCategoryValueVaginalBleeding.medium.rawValue: normalized = 2.0
                    case HKCategoryValueVaginalBleeding.heavy.rawValue: normalized = 3.0
                    default: normalized = nil
                    }
                    guard let value = normalized else { return nil }
                    return Metric(recordId: sample.uuid.uuidString, kind: "MENSTRUATION_FLOW", epochSeconds: Int64(sample.endDate.timeIntervalSince1970), value: value)
                }
                continuation.resume(returning: mapped)
            }
            store.execute(query)
        }
    }

    private func additionalMetrics(from: Date) async -> [Metric] {
        let bpm = HKUnit.count().unitDivided(by: .minute())
        let mgdl = HKUnit.gramUnit(with: .milli).unitDivided(by: HKUnit.literUnit(with: .deci))
        let vo2Unit = HKUnit.literUnit(with: .milli).unitDivided(by: HKUnit.gramUnit(with: .kilo).unitMultiplied(by: .minute()))
        let kmh = HKUnit.meterUnit(with: .kilo).unitDivided(by: .hour())
        var out: [Metric] = []
        out += await quantitySamples(.bloodPressureSystolic, kind: "BLOOD_PRESSURE_SYSTOLIC", unit: .millimeterOfMercury(), from: from)
        out += await quantitySamples(.bloodPressureDiastolic, kind: "BLOOD_PRESSURE_DIASTOLIC", unit: .millimeterOfMercury(), from: from)
        out += await quantitySamples(.oxygenSaturation, kind: "OXYGEN_SATURATION", unit: .percent(), multiplier: 100.0, from: from)
        out += await sleepMetrics(from: from)
        out += await quantitySamples(.restingHeartRate, kind: "RESTING_HEART_RATE", unit: bpm, from: from)
        out += await quantitySamples(.bloodGlucose, kind: "BLOOD_GLUCOSE", unit: mgdl, from: from)
        out += await quantitySamples(.bodyTemperature, kind: "BODY_TEMPERATURE", unit: .degreeCelsius(), from: from)
        out += await quantitySamples(.respiratoryRate, kind: "RESPIRATORY_RATE", unit: bpm, from: from)
        out += await dailySumMetrics(.activeEnergyBurned, kind: "ACTIVE_CALORIES", unit: .kilocalorie(), from: from)
        out += await dailySumMetrics(.distanceWalkingRunning, kind: "DISTANCE_KM", unit: .meterUnit(with: .kilo), from: from)
        out += await quantitySamples(.height, kind: "HEIGHT_CM", unit: .meterUnit(with: .centi), from: from)
        out += await quantitySamples(.bodyFatPercentage, kind: "BODY_FAT_PERCENT", unit: .percent(), multiplier: 100.0, from: from)
        out += await quantitySamples(.heartRateVariabilitySDNN, kind: "HRV_RMSSD_MS", unit: .secondUnit(with: .milli), from: from)
        out += await dailySumMetrics(.basalEnergyBurned, kind: "TOTAL_CALORIES", unit: .kilocalorie(), from: from)
        out += await dailySumMetrics(.appleExerciseTime, kind: "EXERCISE_MINUTES", unit: .minute(), from: from)
        out += await quantitySamples(.vo2Max, kind: "VO2_MAX", unit: vo2Unit, from: from)
        out += await dailySumMetrics(.flightsClimbed, kind: "FLOORS_CLIMBED", unit: .count(), from: from)
        out += await dailySumMetrics(.dietaryWater, kind: "HYDRATION_LITERS", unit: .liter(), from: from)
        out += await dailySumMetrics(.dietaryEnergyConsumed, kind: "DIETARY_CALORIES", unit: .kilocalorie(), from: from)
        out += await quantitySamples(.leanBodyMass, kind: "LEAN_BODY_MASS_KG", unit: .gramUnit(with: .kilo), from: from)
        out += await quantitySamples(.basalBodyTemperature, kind: "BASAL_BODY_TEMPERATURE", unit: .degreeCelsius(), from: from)
        out += await quantitySamples(.walkingSpeed, kind: "SPEED_KMH", unit: kmh, from: from)
        out += await quantitySamples(.runningSpeed, kind: "SPEED_KMH", unit: kmh, from: from)
        out += await dailySumMetrics(.pushCount, kind: "WHEELCHAIR_PUSHES", unit: .count(), from: from)
        out += await categoryDurationMetrics(.mindfulSession, kind: "MINDFULNESS_MINUTES", from: from)
        out += await menstrualFlowMetrics(from: from)
        if #available(iOS 16.0, *) {
            out += await quantitySamples(.runningPower, kind: "POWER_WATTS", unit: .watt(), from: from)
        }
        if #available(iOS 17.0, *) {
            out += await quantitySamples(.cyclingPower, kind: "POWER_WATTS", unit: .watt(), from: from)
        }
        return out
    }

    private func quantityType(_ identifier: HKQuantityTypeIdentifier) throws -> HKQuantityType {
        guard let type = HKObjectType.quantityType(forIdentifier: identifier) else { throw HealthImportError.unsupportedType }
        return type
    }

    private func collection(_ type: HKQuantityType, options: HKStatisticsOptions, from: Date, interval: DateComponents) async throws -> HKStatisticsCollection {
        try await withCheckedThrowingContinuation { continuation in
            let predicate = HKQuery.predicateForSamples(withStart: from, end: nil, options: [])
            let query = HKStatisticsCollectionQuery(quantityType: type, quantitySamplePredicate: predicate, options: options, anchorDate: from, intervalComponents: interval)
            query.initialResultsHandler = { _, result, error in
                if let result {
                    continuation.resume(returning: result)
                } else {
                    continuation.resume(throwing: error ?? HealthImportError.unsupportedType)
                }
            }
            store.execute(query)
        }
    }

    private func dailySteps(from: Date) async throws -> [Steps] {
        let result = try await collection(try quantityType(.stepCount), options: .cumulativeSum, from: from, interval: DateComponents(day: 1))
        var days: [Steps] = []
        result.enumerateStatistics(from: from, to: Date()) { statistics, _ in
            guard let sum = statistics.sumQuantity() else { return }
            days.append(Steps(dayStartEpochSeconds: Int64(statistics.startDate.timeIntervalSince1970), count: sum.doubleValue(for: .count())))
        }
        return days
    }

    private func hourlyHeartRate(from: Date) async throws -> [Heart] {
        let result = try await collection(try quantityType(.heartRate), options: [.discreteMin, .discreteAverage, .discreteMax], from: from, interval: DateComponents(hour: 1))
        let unit = HKUnit.count().unitDivided(by: .minute())
        var hours: [Heart] = []
        result.enumerateStatistics(from: from, to: Date()) { statistics, _ in
            guard let min = statistics.minimumQuantity(), let avg = statistics.averageQuantity(), let max = statistics.maximumQuantity() else { return }
            hours.append(Heart(
                startEpochSeconds: Int64(statistics.startDate.timeIntervalSince1970),
                min: min.doubleValue(for: unit), avg: avg.doubleValue(for: unit), max: max.doubleValue(for: unit)
            ))
        }
        return hours
    }

    // The anchor is local to this read. A failed or cancelled import starts from scratch on retry.
    static func collectWeightPages<Cursor>(check: () throws -> Void,
                                           read: (Cursor?) async throws -> ([Weight], [String], Cursor)) async throws -> [Weight] {
        var cursor: Cursor?
        var weights: [Weight] = []
        while true {
            try check()
            let (page, deleted, next) = try await read(cursor)
            try check()
            let deletedIds = Set(deleted)
            weights.removeAll { deletedIds.contains($0.recordId) }
            weights.append(contentsOf: page)
            if page.isEmpty && deleted.isEmpty { return weights }
            cursor = next
        }
    }

    private func weightSamples(from: Date) async throws -> [Weight] {
        let type = try quantityType(.bodyMass)
        let pageSize = 500
        let predicate = HKQuery.predicateForSamples(withStart: from, end: nil, options: [])
        let kilograms = HKUnit.gramUnit(with: .kilo)
        return try await Self.collectWeightPages(check: checkRequest) { (anchor: HKQueryAnchor?) in
            try await withCheckedThrowingContinuation { continuation in
                let query = HKAnchoredObjectQuery(type: type, predicate: predicate, anchor: anchor, limit: pageSize) { _, samples, deleted, next, error in
                    if let error {
                        continuation.resume(throwing: error)
                    } else if let next {
                        let quantities = (samples ?? []).compactMap { $0 as? HKQuantitySample }
                        guard quantities.count == (samples?.count ?? 0) else {
                            continuation.resume(throwing: HealthImportError.unsupportedType)
                            return
                        }
                        let page = quantities.map { Weight(recordId: $0.uuid.uuidString, epochSeconds: Int64($0.startDate.timeIntervalSince1970), kg: $0.quantity.doubleValue(for: kilograms)) }
                        continuation.resume(returning: (page, (deleted ?? []).map { $0.uuid.uuidString }, next))
                    } else {
                        continuation.resume(throwing: HealthImportError.unavailable)
                    }
                }
                self.store.execute(query)
            }
        }
    }

    private func syncWindow(expected: VitalsSyncContext?) async throws -> (profileId: String, generation: Int64, zoneId: String, replaceFrom: Int64, weightsFrom: Int64) {
        try await withCheckedThrowingContinuation { continuation in
            IosRuntime.shared.vitalsSyncWindow(expected: expected) { profileId, generation, zoneId, replaceFrom, weightsFrom, message in
                if let message {
                    continuation.resume(throwing: HealthImportError.persistFailed(message.localized()))
                } else {
                    continuation.resume(returning: (profileId, generation.int64Value, zoneId, replaceFrom.int64Value, weightsFrom.int64Value))
                }
            }
        }
    }

    /// Returns only after the data is durable in the linked profile's encrypted vitals.
    // Invalidation/cancellation before dispatch prevents the call. After dispatch the bridge owns
    // completion and may commit durably; invalidation does not undo it or report a rollback.
    func persist(_ payload: Payload) async throws {
        let json = try encode(payload)
        try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
            do {
                try requestLock.withLock {
                    try Task.checkCancellation()
                    guard !invalidated else { throw CancellationError() }
                    // Synchronous dispatch only. No lock is held while awaiting completion.
                    ingest(json) { message in
                        if let message {
                            continuation.resume(throwing: HealthImportError.persistFailed(message))
                        } else {
                            continuation.resume()
                        }
                    }
                }
            } catch {
                continuation.resume(throwing: error)
            }
        }
    }
}

enum HealthImportError: LocalizedError {
    case unavailable
    case unsupportedType
    case persistFailed(String)

    var errorDescription: String? {
        switch self {
        case .unavailable: return L10n.text(.healthkit_unavailable)
        case .unsupportedType: return L10n.text(.healthkit_type_unavailable)
        case .persistFailed(let message): return message
        }
    }
}
