// Usage: swift aac_eld_frames.swift SECONDS OUT.frames
//
// Encodes SECONDS of a quiet 440 Hz tone (44100 Hz, stereo) as AAC-ELD frames of 480
// samples, the sound of a mirrored screen, with the encoder of this Mac (AudioToolbox), and
// writes them in the layout of the harness's "audio.frames": each frame behind its length on
// four bytes, big-endian. Prints "frames=N bytes=M". Nothing is played: the encoder works on
// samples computed here and writes a file.
//
// The test sender of the harness has no AAC encoder; it can only pass on frames encoded
// elsewhere, those of a recorded session. make_recording.py puts these frames in a
// synthetic one.
import AudioToolbox
import Foundation

let arguments = CommandLine.arguments
guard arguments.count == 3, let seconds = Double(arguments[1]), seconds > 0 else {
    FileHandle.standardError.write("Usage: swift aac_eld_frames.swift SECONDS OUT.frames\n".data(using: .utf8)!)
    exit(2)
}
let sampleRate = 44_100.0
let channels = 2
let samplesPerFrame = 480

/// The tone, 16 bits, channels interleaved, and how much of it the encoder has taken.
final class Tone {
    let samples: UnsafeMutablePointer<Int16>
    let frames: Int
    var taken = 0

    init(frames: Int) {
        self.frames = frames
        samples = UnsafeMutablePointer<Int16>.allocate(capacity: frames * channels)
        for i in 0..<frames {
            let value = Int16((6_000 * sin(2 * Double.pi * 440 * Double(i % 44_100) / sampleRate)).rounded())
            for channel in 0..<channels { samples[i * channels + channel] = value }
        }
    }
}

var input = AudioStreamBasicDescription(
    mSampleRate: sampleRate, mFormatID: kAudioFormatLinearPCM,
    mFormatFlags: kAudioFormatFlagIsSignedInteger | kAudioFormatFlagIsPacked,
    mBytesPerPacket: UInt32(2 * channels), mFramesPerPacket: 1,
    mBytesPerFrame: UInt32(2 * channels), mChannelsPerFrame: UInt32(channels),
    mBitsPerChannel: 16, mReserved: 0)
var output = AudioStreamBasicDescription(
    mSampleRate: sampleRate, mFormatID: kAudioFormatMPEG4AAC_ELD, mFormatFlags: 0,
    mBytesPerPacket: 0, mFramesPerPacket: UInt32(samplesPerFrame), mBytesPerFrame: 0,
    mChannelsPerFrame: UInt32(channels), mBitsPerChannel: 0, mReserved: 0)

var created: AudioConverterRef?
var status = AudioConverterNew(&input, &output, &created)
guard status == noErr, let converter = created else {
    FileHandle.standardError.write("No AAC-ELD encoder for frames of \(samplesPerFrame) samples (status \(status))\n".data(using: .utf8)!)
    exit(1)
}
defer { AudioConverterDispose(converter) }

// What the encoder really makes: it may have changed the frame length it was asked for.
var made = AudioStreamBasicDescription()
var madeSize = UInt32(MemoryLayout<AudioStreamBasicDescription>.size)
AudioConverterGetProperty(converter, kAudioConverterCurrentOutputStreamDescription, &madeSize, &made)
guard made.mFramesPerPacket == UInt32(samplesPerFrame), made.mFormatID == kAudioFormatMPEG4AAC_ELD else {
    FileHandle.standardError.write("The encoder makes frames of \(made.mFramesPerPacket) samples, not \(samplesPerFrame)\n".data(using: .utf8)!)
    exit(1)
}

let tone = Tone(frames: Int((seconds * sampleRate).rounded()))
let feed: AudioConverterComplexInputDataProc = { _, packetCount, data, _, context in
    let tone = Unmanaged<Tone>.fromOpaque(context!).takeUnretainedValue()
    let frames = min(Int(packetCount.pointee), tone.frames - tone.taken)
    data.pointee.mNumberBuffers = 1
    data.pointee.mBuffers.mNumberChannels = UInt32(channels)
    data.pointee.mBuffers.mData = UnsafeMutableRawPointer(tone.samples + tone.taken * channels)
    data.pointee.mBuffers.mDataByteSize = UInt32(frames * 2 * channels)
    packetCount.pointee = UInt32(frames)
    tone.taken += frames
    return noErr
}

var maximum = UInt32(0)
var maximumSize = UInt32(MemoryLayout<UInt32>.size)
AudioConverterGetProperty(converter, kAudioConverterPropertyMaximumOutputPacketSize, &maximumSize, &maximum)
if maximum == 0 { maximum = 4096 }
let packet = UnsafeMutableRawPointer.allocate(byteCount: Int(maximum), alignment: 16)
var file = Data()
var frames = 0
var bytes = 0
while true {
    var buffers = AudioBufferList(mNumberBuffers: 1, mBuffers: AudioBuffer(
        mNumberChannels: UInt32(channels), mDataByteSize: maximum, mData: packet))
    var packets = UInt32(1)
    var description = AudioStreamPacketDescription()
    status = AudioConverterFillComplexBuffer(converter, feed,
        Unmanaged.passUnretained(tone).toOpaque(), &packets, &buffers, &description)
    guard status == noErr else {
        FileHandle.standardError.write("The encoder failed (status \(status))\n".data(using: .utf8)!)
        exit(1)
    }
    if packets == 0 { break }
    let size = Int(buffers.mBuffers.mDataByteSize)
    var length = UInt32(size).bigEndian
    file.append(Data(bytes: &length, count: 4))
    file.append(Data(bytes: packet, count: size))
    frames += 1
    bytes += size
}
do {
    try file.write(to: URL(fileURLWithPath: arguments[2]))
} catch {
    FileHandle.standardError.write("Cannot write \(arguments[2]): \(error)\n".data(using: .utf8)!)
    exit(1)
}
print("frames=\(frames) bytes=\(bytes)")
