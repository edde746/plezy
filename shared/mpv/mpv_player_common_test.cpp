#include "mpv_player_common.h"

#ifdef NDEBUG
#undef NDEBUG
#endif

#include <atomic>
#include <cassert>
#include <chrono>
#include <clocale>
#include <string>
#include <thread>
#include <vector>

namespace {

using plezy::mpv_common::AudioOutputTransition;
using plezy::mpv_common::AudioRecoveryState;
using plezy::mpv_common::AudioReloadReason;

void TestRequestRegistry() {
  plezy::mpv_common::AsyncRequestRegistry registry;
  bool status_called = false;
  bool command_called = false;
  bool property_called = false;

  const auto status_id = registry.RegisterStatus([&](int error) { status_called = error == -7; });
  mpv_node command_node{};
  const auto command_id = registry.RegisterCommand(
      [&](int error, const mpv_node* result) { command_called = error == -9 && result == &command_node; });
  const auto property_id = registry.RegisterProperty(
      [&](int error, const std::string& value) { property_called = error == -8 && value == "value"; });

  auto status = registry.TakeStatus(status_id);
  auto command = registry.TakeCommand(command_id);
  auto property = registry.TakeProperty(property_id);
  assert(status);
  assert(command);
  assert(property);
  status(-7);
  command(-9, &command_node);
  property(-8, "value");
  assert(status_called);
  assert(command_called);
  assert(property_called);
  assert(!registry.TakeStatus(status_id));
  assert(!registry.TakeCommand(command_id));
  assert(!registry.TakeProperty(property_id));
  // Ids are one namespace: a command id must not surface as another type.
  assert(!registry.TakeStatus(command_id));

  registry.RegisterStatus([](int) {});
  registry.RegisterCommand([](int, const mpv_node*) {});
  registry.RegisterProperty([](int, const std::string&) {});
  auto cancelled = registry.CancelAll();
  assert(cancelled.status.size() == 1);
  assert(cancelled.commands.size() == 1);
  assert(cancelled.properties.size() == 1);
}

// The command reply hands the registered callback mpv's result node only for
// a successful reply; `PlaylistEntryIdFromCommandResult` then reads the entry
// `loadfile` created and refuses anything that is not that map.
void TestCommandReplyResultContract() {
  using namespace plezy::mpv_common;
  const auto sanitize = [](const char* value) { return std::string(value); };

  AsyncRequestRegistry registry;
  const mpv_node* seen_result = nullptr;
  int seen_error = 0;
  const auto id = registry.RegisterCommand([&](int error, const mpv_node* result) {
    seen_error = error;
    seen_result = result;
  });

  const char* keys[] = {"playlist_entry_id"};
  mpv_node values[1]{};
  values[0].format = MPV_FORMAT_INT64;
  values[0].u.int64 = 9000000005LL;
  mpv_node_list map{};
  map.num = 1;
  map.keys = const_cast<char**>(keys);
  map.values = values;
  mpv_event_command command{};
  command.result.format = MPV_FORMAT_NODE_MAP;
  command.result.u.list = &map;
  mpv_event reply{};
  reply.event_id = MPV_EVENT_COMMAND_REPLY;
  reply.reply_userdata = id;
  reply.data = &command;
  assert(DispatchReplyEvent(registry, &reply, sanitize));
  assert(seen_error == 0);
  assert(seen_result == &command.result);
  int64_t entry_id = 0;
  assert(PlaylistEntryIdFromCommandResult(seen_result, &entry_id));
  assert(entry_id == 9000000005LL);

  // A failed reply never exposes the result slot.
  const auto failed_id = registry.RegisterCommand([&](int error, const mpv_node* result) {
    seen_error = error;
    seen_result = result;
  });
  reply.reply_userdata = failed_id;
  reply.error = MPV_ERROR_COMMAND;
  assert(DispatchReplyEvent(registry, &reply, sanitize));
  assert(seen_error == MPV_ERROR_COMMAND);
  assert(seen_result == nullptr);

  // A SET_PROPERTY_REPLY with a command's id completes nothing: the types are
  // distinct registries sharing one id space.
  const auto stranded_id = registry.RegisterCommand([&](int, const mpv_node*) { assert(false); });
  mpv_event property_reply{};
  property_reply.event_id = MPV_EVENT_SET_PROPERTY_REPLY;
  property_reply.reply_userdata = stranded_id;
  assert(DispatchReplyEvent(registry, &property_reply, sanitize));
  assert(registry.TakeCommand(stranded_id));

  // Only an INT64 `playlist_entry_id` inside a map counts.
  assert(!PlaylistEntryIdFromCommandResult(nullptr, &entry_id));
  mpv_node none{};
  none.format = MPV_FORMAT_NONE;
  assert(!PlaylistEntryIdFromCommandResult(&none, &entry_id));
  const char* other_keys[] = {"other"};
  mpv_node_list other_map{};
  other_map.num = 1;
  other_map.keys = const_cast<char**>(other_keys);
  other_map.values = values;
  mpv_node other{};
  other.format = MPV_FORMAT_NODE_MAP;
  other.u.list = &other_map;
  assert(!PlaylistEntryIdFromCommandResult(&other, &entry_id));
  values[0].format = MPV_FORMAT_DOUBLE;
  values[0].u.double_ = 1.0;
  assert(!PlaylistEntryIdFromCommandResult(&command.result, &entry_id));
}

void TestConcurrentRequestCompletion() {
  for (int iteration = 0; iteration < 200; ++iteration) {
    plezy::mpv_common::AsyncRequestRegistry registry;
    std::atomic<int> completions{0};
    const auto id = registry.RegisterStatus([&](int) { completions.fetch_add(1); });
    std::atomic<bool> start{false};

    std::thread taker([&]() {
      while (!start.load(std::memory_order_acquire)) {
      }
      auto callback = registry.TakeStatus(id);
      if (callback) callback(0);
    });
    std::thread canceller([&]() {
      while (!start.load(std::memory_order_acquire)) {
      }
      auto cancelled = registry.CancelAll();
      for (auto& callback : cancelled.status) {
        callback(MPV_ERROR_UNINITIALIZED);
      }
    });

    start.store(true, std::memory_order_release);
    taker.join();
    canceller.join();
    assert(completions.load() == 1);
  }
}

void TestSetPropertyResultContract() {
  using namespace plezy::mpv_common;

  assert(std::string(kSetPropertyFailedCode) == "SET_PROPERTY_FAILED");
  assert(std::string(kSetPropertyNotInitializedCode) == "NOT_INITIALIZED");
  assert(SetPropertyStatusSucceeded(MPV_ERROR_SUCCESS));
  assert(SetPropertyStatusSucceeded(1));

  assert(!SetPropertyStatusSucceeded(MPV_ERROR_UNINITIALIZED));

  assert(std::string(SetPropertyErrorCode(MPV_ERROR_UNINITIALIZED)) == kSetPropertyNotInitializedCode);

  constexpr int kRejectedStatuses[] = {
      MPV_ERROR_INVALID_PARAMETER,
      MPV_ERROR_PROPERTY_ERROR,
      -1,
  };
  for (const int status : kRejectedStatuses) {
    assert(!SetPropertyStatusSucceeded(status));
    assert(std::string(SetPropertyErrorCode(status)) == kSetPropertyFailedCode);
  }

  constexpr int kDescribedStatuses[] = {
      MPV_ERROR_INVALID_PARAMETER,
      MPV_ERROR_PROPERTY_ERROR,
      -1,
      MPV_ERROR_UNINITIALIZED,
  };
  for (const int status : kDescribedStatuses) {
    const std::string description = SetPropertyErrorDescription(status);
    assert(!description.empty());
    assert(description.size() <= kSetPropertyErrorDescriptionLimit);
    assert(description.find("caller-secret") == std::string::npos);
  }
}

void TestPropertyObservationRegistry() {
  plezy::mpv_common::PropertyObservationRegistry registry;
  const auto first = registry.Register("pause", "bool", 17);
  const auto duplicate = registry.Register("pause", "string", 99);
  const auto node = registry.Register("track-list", "node", 18);

  assert(first.added);
  assert(first.format == MPV_FORMAT_FLAG);
  assert(!duplicate.added);
  assert(node.added);
  assert(node.format == MPV_FORMAT_NODE);

  int id = 0;
  assert(registry.LookupId("pause", &id));
  assert(id == 17);
  assert(!registry.LookupId("missing", &id));
  registry.Clear();
  assert(!registry.LookupId("pause", &id));
}

void TestConcurrentPropertyObservationRegistry() {
  constexpr int kPropertyCount = 512;
  constexpr int kClearRounds = 32;
  plezy::mpv_common::PropertyObservationRegistry registry;
  std::vector<std::string> names;
  names.reserve(kPropertyCount);
  for (int i = 0; i < kPropertyCount; ++i) {
    names.push_back("property-" + std::to_string(i));
  }

  std::atomic<bool> start{false};
  std::atomic<bool> writer_done{false};
  std::thread writer([&]() {
    while (!start.load(std::memory_order_acquire)) {
    }
    for (int round = 0; round < kClearRounds; ++round) {
      for (int i = 0; i < kPropertyCount; ++i) {
        registry.Register(names[i], "int64", 1000 + i);
      }
    }
    writer_done.store(true, std::memory_order_release);
  });
  std::thread reader([&]() {
    while (!start.load(std::memory_order_acquire)) {
    }
    while (!writer_done.load(std::memory_order_acquire)) {
      for (int i = 0; i < kPropertyCount; ++i) {
        int id = 0;
        if (registry.LookupId(names[i], &id)) {
          assert(id == 1000 + i);
        }
      }
    }
  });
  std::thread clearer([&]() {
    while (!start.load(std::memory_order_acquire)) {
    }
    for (int round = 0; round < kClearRounds; ++round) {
      registry.Clear();
      std::this_thread::yield();
    }
  });

  start.store(true, std::memory_order_release);
  writer.join();
  reader.join();
  clearer.join();

  registry.Clear();
  for (int i = 0; i < kPropertyCount; ++i) {
    const auto request = registry.Register(names[i], "int64", 1000 + i);
    assert(request.added);
  }
  for (int i = 0; i < kPropertyCount; ++i) {
    int id = 0;
    assert(registry.LookupId(names[i], &id));
    assert(id == 1000 + i);
  }
}

void TestResumeRecoverySchedule() {
  AudioRecoveryState state;
  const auto start = AudioRecoveryState::Clock::time_point{};
  state.SetFileLoaded(true);
  state.RequestResume();

  assert(state.NextReload(start).reason == AudioReloadReason::kNone);
  assert(state.HasPendingWork());
  assert(state.NextReload(start + std::chrono::milliseconds(1499)).reason == AudioReloadReason::kNone);

  const auto first = state.NextReload(start + std::chrono::milliseconds(1500));
  assert(first.reason == AudioReloadReason::kResume);
  assert(first.attempt == 1);
  assert(!first.exhausted);
  assert(state.CompleteReload(first.request_generation));

  const auto second = state.NextReload(start + std::chrono::milliseconds(6000));
  assert(second.reason == AudioReloadReason::kResume);
  assert(second.attempt == 2);
  assert(state.CompleteReload(second.request_generation));
  assert(!state.HasPendingWork());
}

void TestConcurrentAudioRecoveryState() {
  AudioRecoveryState state;
  const auto start = AudioRecoveryState::Clock::time_point{};
  state.SetFileLoaded(true);
  std::atomic<bool> begin{false};

  std::thread resume([&]() {
    while (!begin.load(std::memory_order_acquire)) {
    }
    for (int i = 0; i < 1000; ++i) state.RequestResume();
  });
  std::thread device([&]() {
    while (!begin.load(std::memory_order_acquire)) {
    }
    for (int i = 0; i < 1000; ++i) {
      state.SetCurrentAudioOutputNull(true, start);
      state.OnAudioDeviceListChanged(start);
    }
  });
  std::thread timer([&]() {
    while (!begin.load(std::memory_order_acquire)) {
    }
    for (int i = 0; i < 1000; ++i) {
      const auto action = state.NextReload(start + std::chrono::hours(1));
      if (action.reason != AudioReloadReason::kNone) {
        state.CompleteReload(action.request_generation);
      }
    }
  });

  begin.store(true, std::memory_order_release);
  resume.join();
  device.join();
  timer.join();
  state.SetFileLoaded(false);
  assert(!state.HasPendingWork());
}

void TestFileBoundaryRestartsNullRecoveryOnlyAfterLoad() {
  AudioRecoveryState state;
  const auto start = AudioRecoveryState::Clock::time_point{};
  state.SetFileLoaded(true, start);
  assert(state.SetCurrentAudioOutputNull(true, start) == AudioOutputTransition::kFellBackToNull);
  assert(state.HasPendingWork());

  state.SetFileLoaded(false, start + std::chrono::milliseconds(100));
  assert(!state.HasPendingWork());
  assert(!state.OnAudioDeviceListChanged(start + std::chrono::milliseconds(200)));

  state.SetFileLoaded(true, start + std::chrono::milliseconds(300));
  assert(state.HasPendingWork());
  assert(state.NextReload(start + std::chrono::milliseconds(799)).reason == AudioReloadReason::kNone);
  const auto retry = state.NextReload(start + std::chrono::milliseconds(800));
  assert(retry.reason == AudioReloadReason::kNullFallback);
  assert(retry.attempt == 1);
}

void TestNullFallbackRecoverySchedule() {
  AudioRecoveryState state;
  const auto start = AudioRecoveryState::Clock::time_point{};
  state.SetFileLoaded(true);
  assert(state.SetCurrentAudioOutputNull(true, start) == AudioOutputTransition::kFellBackToNull);

  auto action = state.NextReload(start + std::chrono::milliseconds(500));
  assert(action.reason == AudioReloadReason::kNullFallback);
  assert(action.attempt == 1);
  assert(state.CompleteReload(action.request_generation));

  action = state.NextReload(start + std::chrono::milliseconds(1000));
  assert(action.reason == AudioReloadReason::kNullFallback);
  assert(action.attempt == 2);
  assert(state.CompleteReload(action.request_generation));

  action = state.NextReload(start + std::chrono::milliseconds(2000));
  assert(action.reason == AudioReloadReason::kNullFallback);
  assert(action.attempt == 3);
  assert(state.CompleteReload(action.request_generation));

  action = state.NextReload(start + std::chrono::milliseconds(4000));
  assert(action.reason == AudioReloadReason::kNullFallback);
  assert(action.attempt == 4);
  assert(state.CompleteReload(action.request_generation));

  action = state.NextReload(start + std::chrono::milliseconds(8000));
  assert(action.reason == AudioReloadReason::kNullFallback);
  assert(action.attempt == 5);
  assert(action.exhausted);
  // Nothing else may be issued while the last reload is in flight, and the
  // give-up is owed - not issued - until it has completed.
  assert(state.NextReload(start + std::chrono::hours(1)).reason == AudioReloadReason::kNone);
  assert(state.HasPendingWork());
  assert(state.CompleteReload(action.request_generation));
  assert(state.HasPendingWork());

  // The completed reload has the same backoff as every earlier one to bring a
  // real AO back before the give-up.
  assert(state.NextReload(start + std::chrono::milliseconds(8100)).reason == AudioReloadReason::kNone);
  assert(state.HasPendingWork());
  action = state.NextReload(start + std::chrono::milliseconds(16000));
  assert(action.reason == AudioReloadReason::kGiveUp);
  assert(action.attempt == 5);
  assert(!state.HasPendingWork());
  assert(state.NextReload(start + std::chrono::hours(1)).reason == AudioReloadReason::kNone);

  assert(state.OnAudioDeviceListChanged(start + std::chrono::milliseconds(17000)));
  action = state.NextReload(start + std::chrono::milliseconds(17250));
  assert(action.reason == AudioReloadReason::kNullFallback);
  assert(action.attempt == 1);
  assert(state.CompleteReload(action.request_generation));

  assert(
      state.SetCurrentAudioOutputNull(false, start + std::chrono::milliseconds(17300)) ==
      AudioOutputTransition::kRecovered);
  assert(!state.HasPendingWork());
}

// A current-ao PROPERTY_CHANGE as libmpv delivers it: a string value, or
// MPV_FORMAT_NONE while the core has no AO at all (mid ao-reload).
plezy::mpv_common::AudioRecoveryNotice ObserveCurrentAo(
    AudioRecoveryState& state, const char* value, AudioRecoveryState::Clock::time_point now) {
  char* data = const_cast<char*>(value);
  mpv_event_property prop{};
  prop.name = "current-ao";
  prop.format = value ? MPV_FORMAT_STRING : MPV_FORMAT_NONE;
  prop.data = value ? static_cast<void*>(&data) : nullptr;
  mpv_event event{};
  event.event_id = MPV_EVENT_PROPERTY_CHANGE;
  event.data = &prop;
  return plezy::mpv_common::ObserveAudioRecoveryProperty(state, &event, &prop, now);
}

// Every ao-reload takes current-ao through unavailable and back to "null"
// when the device is still gone. That round trip is the reload itself, not a
// recovery: the budget must count down through it to the give-up rather than
// refill on every pass.
void TestTransientUnavailableAoDoesNotResetBudget() {
  AudioRecoveryState state;
  const auto start = AudioRecoveryState::Clock::time_point{};
  state.SetFileLoaded(true, start);
  const auto fell_back = ObserveCurrentAo(state, "null", start);
  assert(fell_back.message != nullptr && fell_back.scheduled_work);

  const int schedule_ms[] = {500, 1000, 2000, 4000, 8000};
  for (int attempt = 1; attempt <= 5; ++attempt) {
    const auto due = start + std::chrono::milliseconds(schedule_ms[attempt - 1]);
    assert(state.NextReload(due - std::chrono::milliseconds(1)).reason == AudioReloadReason::kNone);
    const auto action = state.NextReload(due);
    assert(action.reason == AudioReloadReason::kNullFallback);
    assert(action.attempt == attempt);
    assert(action.exhausted == (attempt == 5));

    const auto unavailable = ObserveCurrentAo(state, nullptr, due + std::chrono::milliseconds(10));
    assert(unavailable.message == nullptr && !unavailable.scheduled_work);
    const auto still_null = ObserveCurrentAo(state, "null", due + std::chrono::milliseconds(20));
    assert(still_null.message == nullptr && !still_null.scheduled_work);
    assert(state.CompleteReload(action.request_generation));
  }

  assert(state.HasPendingWork());
  assert(state.NextReload(start + std::chrono::milliseconds(8100)).reason == AudioReloadReason::kNone);
  const auto give_up = state.NextReload(start + std::chrono::milliseconds(16000));
  assert(give_up.reason == AudioReloadReason::kGiveUp);
  assert(give_up.attempt == 5);
  assert(!state.HasPendingWork());
  assert(state.NextReload(start + std::chrono::hours(1)).reason == AudioReloadReason::kNone);
}

// A real AO that shows up between reloads and is gone again inside the stable
// window is the same outage flapping, so the episode continues with its
// remaining attempts and backoff; one that lasts the whole window ended it,
// and the next fall back to null starts afresh.
void TestBriefRealAoInsideWindowKeepsEpisodeBudget() {
  AudioRecoveryState state;
  const auto start = AudioRecoveryState::Clock::time_point{};
  state.SetFileLoaded(true, start);
  assert(ObserveCurrentAo(state, "null", start).scheduled_work);

  auto action = state.NextReload(start + std::chrono::milliseconds(500));
  assert(action.reason == AudioReloadReason::kNullFallback && action.attempt == 1);
  assert(state.CompleteReload(action.request_generation));

  const auto recovered = ObserveCurrentAo(state, "pulse", start + std::chrono::seconds(1));
  assert(recovered.message != nullptr && !recovered.scheduled_work);
  assert(!state.HasPendingWork());
  assert(state.NextReload(start + std::chrono::milliseconds(1500)).reason == AudioReloadReason::kNone);

  assert(ObserveCurrentAo(state, "null", start + std::chrono::seconds(2)).scheduled_work);
  assert(state.HasPendingWork());
  assert(state.NextReload(start + std::chrono::milliseconds(2999)).reason == AudioReloadReason::kNone);
  action = state.NextReload(start + std::chrono::milliseconds(3000));
  assert(action.reason == AudioReloadReason::kNullFallback);
  assert(action.attempt == 2);
  assert(state.CompleteReload(action.request_generation));

  ObserveCurrentAo(state, "pulse", start + std::chrono::milliseconds(3100));
  assert(ObserveCurrentAo(state, "null", start + std::chrono::milliseconds(13100)).scheduled_work);
  assert(state.NextReload(start + std::chrono::milliseconds(13599)).reason == AudioReloadReason::kNone);
  action = state.NextReload(start + std::chrono::milliseconds(13600));
  assert(action.reason == AudioReloadReason::kNullFallback);
  assert(action.attempt == 1);
}

void TestGiveUpFiresOnceAndRearms() {
  AudioRecoveryState state;
  const auto start = AudioRecoveryState::Clock::time_point{};
  state.SetFileLoaded(true, start);
  assert(state.SetCurrentAudioOutputNull(true, start) == AudioOutputTransition::kFellBackToNull);

  const auto exhaust = [&state](AudioRecoveryState::Clock::time_point from) {
    const int schedule_ms[] = {500, 1000, 2000, 4000, 8000};
    for (int attempt = 1; attempt <= 5; ++attempt) {
      const auto action = state.NextReload(from + std::chrono::milliseconds(schedule_ms[attempt - 1]));
      assert(action.reason == AudioReloadReason::kNullFallback && action.attempt == attempt);
      assert(state.CompleteReload(action.request_generation));
    }
    assert(state.NextReload(from + std::chrono::milliseconds(15999)).reason == AudioReloadReason::kNone);
    const auto give_up = state.NextReload(from + std::chrono::milliseconds(16000));
    assert(give_up.reason == AudioReloadReason::kGiveUp);
    assert(state.NextReload(from + std::chrono::milliseconds(16100)).reason == AudioReloadReason::kNone);
    assert(!state.HasPendingWork());
  };
  exhaust(start);

  // The device list moving is the one thing worth a second episode without a
  // file boundary, and it owes its own give-up in turn.
  assert(state.OnAudioDeviceListChanged(start + std::chrono::seconds(17)));
  assert(state.HasPendingWork());
  exhaust(start + std::chrono::milliseconds(16750));

  // The file the give-up ended is gone; the next one gets a fresh budget even
  // though the AO never left null.
  state.SetFileLoaded(false, start + std::chrono::seconds(34));
  assert(!state.HasPendingWork());
  state.SetFileLoaded(true, start + std::chrono::seconds(35));
  assert(state.HasPendingWork());
  const auto retry = state.NextReload(start + std::chrono::milliseconds(35500));
  assert(retry.reason == AudioReloadReason::kNullFallback);
  assert(retry.attempt == 1);
}

void TestUnloadedResumeIsConsumed() {
  AudioRecoveryState state;
  const auto start = AudioRecoveryState::Clock::time_point{};

  state.RequestResume();
  assert(!state.HasPendingWork());
  assert(state.NextReload(start + std::chrono::hours(1)).reason == AudioReloadReason::kNone);

  state.SetFileLoaded(true, start);
  assert(!state.HasPendingWork());
}

void TestStaleReloadCompletionCannotClearCurrentRequest() {
  AudioRecoveryState state;
  const auto start = AudioRecoveryState::Clock::time_point{};
  state.SetFileLoaded(true, start);
  assert(state.SetCurrentAudioOutputNull(true, start) == AudioOutputTransition::kFellBackToNull);
  const auto old_request = state.NextReload(start + std::chrono::milliseconds(500));
  assert(old_request.reason == AudioReloadReason::kNullFallback);

  state.SetFileLoaded(false, start + std::chrono::milliseconds(600));
  // The skip is inside the outage, so the next file resumes the episode: its
  // second attempt, after the 1000 ms backoff the first one left behind.
  state.SetFileLoaded(true, start + std::chrono::milliseconds(700));
  assert(state.NextReload(start + std::chrono::milliseconds(1699)).reason == AudioReloadReason::kNone);
  const auto current_request = state.NextReload(start + std::chrono::milliseconds(1700));
  assert(current_request.reason == AudioReloadReason::kNullFallback);
  assert(current_request.attempt == 2);
  assert(current_request.request_generation != old_request.request_generation);

  assert(!state.CompleteReload(old_request.request_generation));
  assert(state.NextReload(start + std::chrono::hours(1)).reason == AudioReloadReason::kNone);
  assert(state.CompleteReload(current_request.request_generation));
}

// Renders the shared node walk into text so its bounds can be asserted on
// every platform, without a platform value type in the way.
struct TextNodeBuilder {
  using Value = std::string;
  using ListBuilder = std::string;
  using MapBuilder = std::string;

  static Value Null() { return "null"; }
  static Value Boolean(bool value) { return value ? "true" : "false"; }
  static Value Int(int64_t value) { return std::to_string(value); }
  static Value Double(double value) { return std::to_string(value); }
  static Value String(const char* value, size_t length) { return "'" + std::string(value, length) + "'"; }

  static ListBuilder NewList() { return std::string("["); }
  static void Append(ListBuilder& list, Value value) { list += value + ","; }
  static Value FinishList(ListBuilder list) { return list + "]"; }

  static MapBuilder NewMap() { return std::string("{"); }
  static void Insert(MapBuilder& map, const char* key, size_t key_length, Value value) {
    map += std::string(key, key_length) + ":" + value + ",";
  }
  static Value FinishMap(MapBuilder map) { return map + "}"; }
  static void AbandonMap(MapBuilder& map) { map += "<abandoned>"; }
};

void TestNodeConversionBounds() {
  using plezy::mpv_common::ConvertNode;
  using plezy::mpv_common::NodeConversionBudget;

  char value[] = "hello";
  mpv_node text{};
  text.format = MPV_FORMAT_STRING;
  text.u.string = value;
  assert(ConvertNode<TextNodeBuilder>(&text) == "'hello'");

  // Missing storage is never trusted: no node, no string, no list.
  assert(ConvertNode<TextNodeBuilder>(nullptr) == "null");
  text.u.string = nullptr;
  assert(ConvertNode<TextNodeBuilder>(&text) == "null");

  mpv_node array{};
  array.format = MPV_FORMAT_NODE_ARRAY;
  array.u.list = nullptr;
  assert(ConvertNode<TextNodeBuilder>(&array) == "null");

  // Neither a negative nor an implausible length reaches the builder.
  mpv_node entry{};
  entry.format = MPV_FORMAT_INT64;
  entry.u.int64 = 7;
  mpv_node_list negative{-1, &entry, nullptr};
  array.u.list = &negative;
  assert(ConvertNode<TextNodeBuilder>(&array) == "null");
  mpv_node_list oversized{plezy::mpv_common::kMaxNodeEntries + 1, &entry, nullptr};
  array.u.list = &oversized;
  assert(ConvertNode<TextNodeBuilder>(&array) == "null");

  mpv_node_list single{1, &entry, nullptr};
  array.u.list = &single;
  assert(ConvertNode<TextNodeBuilder>(&array) == "[7,]");

  // A map with a null key is voided rather than half-converted.
  char* missing_key[] = {nullptr};
  mpv_node_list keyless{1, &entry, missing_key};
  mpv_node map{};
  map.format = MPV_FORMAT_NODE_MAP;
  map.u.list = &keyless;
  assert(ConvertNode<TextNodeBuilder>(&map) == "null");

  // Depth, entry, and byte budgets each stop the walk.
  std::vector<mpv_node> chain(plezy::mpv_common::kMaxNodeDepth + 1);
  std::vector<mpv_node_list> links(chain.size());
  chain.back() = entry;
  for (size_t i = chain.size() - 1; i > 0; --i) {
    links[i - 1] = mpv_node_list{1, &chain[i], nullptr};
    chain[i - 1].format = MPV_FORMAT_NODE_ARRAY;
    chain[i - 1].u.list = &links[i - 1];
  }
  assert(ConvertNode<TextNodeBuilder>(&chain[0]).find('7') == std::string::npos);

  NodeConversionBudget entries{2, 1024};
  assert(ConvertNode<TextNodeBuilder>(&array, 0, &entries) == "[7,]");
  assert(entries.remaining_entries == 0);
  assert(ConvertNode<TextNodeBuilder>(&array, 0, &entries) == "null");

  NodeConversionBudget bytes{8, 4};
  text.u.string = value;
  assert(ConvertNode<TextNodeBuilder>(&text, 0, &bytes) == "null");
  assert(bytes.remaining_bytes == 4);
}

void TestHdrHelpers() {
  assert(plezy::mpv_common::ParseEnabledFlag("yes"));
  assert(plezy::mpv_common::ParseEnabledFlag("true"));
  assert(plezy::mpv_common::ParseEnabledFlag("1"));
  assert(!plezy::mpv_common::ParseEnabledFlag("no"));
  assert(std::string(plezy::mpv_common::TargetColorspaceHint(true)) == "auto");
  assert(std::string(plezy::mpv_common::TargetColorspaceHint(false)) == "no");
}

bool ReadMpvPropertyIfPresent(mpv_handle* mpv, const char* name, std::string* out) {
  char* raw = mpv_get_property_string(mpv, name);
  if (raw == nullptr) return false;
  *out = raw;
  mpv_free(raw);
  return true;
}

std::string ReadRequiredMpvProperty(mpv_handle* mpv, const char* name) {
  std::string value;
  const bool present = ReadMpvPropertyIfPresent(mpv, name, &value);
  assert(present);
  return value;
}

void TestApplyCommonStartupOptionsDisablesBuiltinUiScripts() {
  std::setlocale(LC_NUMERIC, "C");

  mpv_handle* video_mpv = mpv_create();
  assert(video_mpv != nullptr);
  assert(mpv_set_option_string(video_mpv, "config", "no") == 0);
  assert(mpv_set_option_string(video_mpv, "vo", "null") == 0);
  assert(mpv_set_option_string(video_mpv, "ao", "null") == 0);
  plezy::mpv_common::ApplyCommonStartupOptions(video_mpv, false);
  assert(mpv_initialize(video_mpv) == 0);

  assert(ReadRequiredMpvProperty(video_mpv, "osc") == "no");
  assert(ReadRequiredMpvProperty(video_mpv, "ytdl") == "no");
  assert(ReadRequiredMpvProperty(video_mpv, "load-stats-overlay") == "no");
  assert(ReadRequiredMpvProperty(video_mpv, "load-console") == "no");
  assert(ReadRequiredMpvProperty(video_mpv, "load-scripts") == "yes");
  // Added across mpv 0.38-0.39; must be "no" on every libmpv that defines them.
  constexpr const char* kNewerBuiltinScripts[] = {
      "load-commands",
      "load-select",
      "load-positioning",
      "load-context-menu",
  };
  for (const char* opt : kNewerBuiltinScripts) {
    std::string value;
    if (ReadMpvPropertyIfPresent(video_mpv, opt, &value)) {
      assert(value == "no");
    }
  }
  mpv_terminate_destroy(video_mpv);

  mpv_handle* audio_mpv = mpv_create();
  assert(audio_mpv != nullptr);
  assert(mpv_set_option_string(audio_mpv, "config", "no") == 0);
  assert(mpv_set_option_string(audio_mpv, "vo", "null") == 0);
  assert(mpv_set_option_string(audio_mpv, "ao", "null") == 0);
  plezy::mpv_common::ApplyCommonStartupOptions(audio_mpv, true);
  assert(mpv_initialize(audio_mpv) == 0);
  assert(ReadRequiredMpvProperty(audio_mpv, "vid") == "no");
  assert(ReadRequiredMpvProperty(audio_mpv, "force-window") == "no");
  assert(ReadRequiredMpvProperty(audio_mpv, "audio-display") == "no");
  assert(ReadRequiredMpvProperty(audio_mpv, "gapless-audio") == "weak");
  assert(ReadRequiredMpvProperty(audio_mpv, "load-stats-overlay") == "no");
  mpv_terminate_destroy(audio_mpv);
}

// #2513: from an error END_FILE to the end of that drain, log lines go out at
// once and everything else waits, the end-file first, for Release.
void TestErrorEndFileHold() {
  using plezy::mpv_common::ErrorEndFileHold;
  using plezy::mpv_common::IsErrorEndFile;

  mpv_event_end_file end{};
  end.reason = MPV_END_FILE_REASON_ERROR;
  mpv_event event{};
  event.event_id = MPV_EVENT_END_FILE;
  event.data = &end;
  assert(IsErrorEndFile(&event));
  // A file that ended cleanly has no failure lines to wait for.
  end.reason = MPV_END_FILE_REASON_EOF;
  assert(!IsErrorEndFile(&event));
  end.reason = MPV_END_FILE_REASON_ERROR;
  event.data = nullptr;
  assert(!IsErrorEndFile(&event));
  assert(!IsErrorEndFile(nullptr));

  ErrorEndFileHold<std::string> hold;
  assert(!hold.ShouldHold(false));
  hold.Begin();
  assert(!hold.ShouldHold(true));
  assert(hold.ShouldHold(false));
  hold.Hold("end-file");
  hold.Hold("idle");
  // A second failed entry in the same drain queues behind the first.
  hold.Begin();
  hold.Hold("end-file 2");
  assert((hold.Release() == std::vector<std::string>{"end-file", "idle", "end-file 2"}));
  // The hold ends with the drain.
  assert(!hold.ShouldHold(false));
  assert(hold.Release().empty());

  // Nothing is counted outside a hold.
  assert(!hold.CountDequeued());
  // The events after the error end-file that a hold waits through: the
  // overflow notice mpv reads out first when its log buffer overflowed, then
  // every line of that full verbose buffer (10000, player/client.c). The lines
  // explaining a failure are the newest, so none of the rest may release the
  // hold early. A second error end-file inside the hold does not restart the
  // count.
  assert(hold.Begin());
  for (int line = 0; line < 10000; ++line) {
    if (line == 5000) assert(!hold.Begin());
    assert(!hold.CountDequeued());
  }
  assert(hold.CountDequeued());
  hold.Release();
  // The next hold waits through all of them again.
  assert(hold.Begin());
  assert(!hold.CountDequeued());
  hold.Release();
}

}  // namespace

int main() {
  TestRequestRegistry();
  TestCommandReplyResultContract();
  TestConcurrentRequestCompletion();
  TestSetPropertyResultContract();
  TestPropertyObservationRegistry();
  TestConcurrentPropertyObservationRegistry();
  TestResumeRecoverySchedule();
  TestConcurrentAudioRecoveryState();
  TestNullFallbackRecoverySchedule();
  TestTransientUnavailableAoDoesNotResetBudget();
  TestBriefRealAoInsideWindowKeepsEpisodeBudget();
  TestGiveUpFiresOnceAndRearms();
  TestFileBoundaryRestartsNullRecoveryOnlyAfterLoad();
  TestUnloadedResumeIsConsumed();
  TestStaleReloadCompletionCannotClearCurrentRequest();
  TestNodeConversionBounds();
  TestHdrHelpers();
  TestApplyCommonStartupOptionsDisablesBuiltinUiScripts();
  TestErrorEndFileHold();
  return 0;
}
