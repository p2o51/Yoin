// Asks this Mac's Apple Intelligence for Home's greetings on the days of shared's HomeGreetingDaysReport (YOI-227),
// as iOS does (AppleOnDeviceTextModel): guided generation, the same sampling. macOS 26+, Apple Intelligence on.
//   swift scripts/greeting-days.swift prompts.json answers.json [times]
import Foundation
import FoundationModels

@Generable(description: "Three short daily greetings for morning, afternoon, and evening on the Home header")
struct HomeGreetingSchema {
    @Guide(description: "Short morning greeting (single line, no emojis)")
    var morning: String
    @Guide(description: "Short afternoon greeting (single line, no emojis)")
    var afternoon: String
    @Guide(description: "Short evening greeting (single line, no emojis)")
    var evening: String
}

let arguments = CommandLine.arguments
guard arguments.count >= 3 else { fatalError("greeting-days.swift prompts.json answers.json [times]") }
let availability = SystemLanguageModel.default.availability
guard case .available = availability else {
    print("Apple Intelligence: \(availability)")
    exit(1)
}
let prompts = try JSONSerialization.jsonObject(with: Data(contentsOf: URL(fileURLWithPath: arguments[1]))) as! [[String: Any]]
var answers: [[String: Any]] = []
for prompt in prompts {
    for run in 1...(arguments.count > 3 ? Int(arguments[3])! : 5) {
        var answer: [String: Any] = prompt.filter { ["date", "lang", "noCues"].contains($0.key) }
        answer["run"] = run
        do {
            let session = LanguageModelSession(instructions: prompt["instructions"] as! String)
            let said = try await session.respond(to: prompt["prompt"] as! String, generating: HomeGreetingSchema.self,
                                                 options: GenerationOptions(temperature: 0.55, maximumResponseTokens: 128)).content
            answer["morning"] = said.morning
            answer["afternoon"] = said.afternoon
            answer["evening"] = said.evening
        } catch {
            answer["error"] = String(describing: error).prefix(80).description
        }
        print(answer)
        answers.append(answer)
    }
    try JSONSerialization.data(withJSONObject: answers, options: [.sortedKeys]).write(to: URL(fileURLWithPath: arguments[2]))
}
