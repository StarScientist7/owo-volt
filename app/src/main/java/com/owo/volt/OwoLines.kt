package com.owo.volt

// What Volt's OWO says. Short, calm, a little proud of his tools; never alarming (the siren does that job).
// Facts are well-established ones only: OWO must never teach anyone something false.

import kotlin.random.Random

object OwoLines {
    private fun pick(vararg s: String) = s[Random.nextInt(s.size)]

    fun plug() = pick("charging! ⚡", "power in! ⚡", "ahh, that's the stuff ⚡", "filling up 🔋")
    fun full() = pick("100%! you can unplug me 🔋", "full! time to unplug 🔋", "tank's full. unplug when you can")
    fun hot() = pick("it's getting warm in here 🥵", "phew, hot! give me some air", "too hot! out of the sun, please")
    fun cut(dur: String) = pick("lights out! I'm timing it 🏮", "power cut. lantern's on 🏮", "dark in here… $dur so far")
    fun back(dur: String) = pick("power's back! the cut lasted $dur", "lights on! that was $dur ⚡", "we're back. $dur without power")
    fun guard() = pick("on guard 👀", "nobody touches this charger 👀", "I'll keep watch 👀")
    fun disarm() = pick("standing down", "guard off. at ease 🫡")

    fun morning() = pick("good morning ☀", "morning! all systems go ⚡", "rise and shine ☀")
    fun late() = pick("late shift? 🌙", "still up? charge up and rest 🌙")
    fun low(level: Int) = pick("$level%… find a charger soon?", "running low: $level% 🔋")

    fun tap() = pick("hi!", "safety first ⛑", "OWO at your service!", "all readings normal", "o w o")
    fun wake() = pick("I was NOT asleep 👀", "huh? just resting my eyes", "power-saving mode…")
    fun drop() = pick("wheee!", "whoa, my hat!", "careful, I'm fragile!", "again! again!")

    fun fact() = "did you know? " + FACTS[Random.nextInt(FACTS.size)]
    private val FACTS = listOf(
        "Alessandro Volta built the first electric battery, the voltaic pile, in 1800.",
        "the volt is named after Alessandro Volta.",
        "heat makes a phone battery age faster.",
        "keeping a lithium-ion battery between about 20% and 80% can help it last longer.",
        "phones charge fastest when nearly empty and slow down near full.",
        "a lightning bolt can be about five times hotter than the surface of the Sun.",
        "Benjamin Franklin flew his famous kite in a thunderstorm in 1752.",
        "an electric eel can produce a shock of over 600 volts.",
        "Sony sold the first commercial lithium-ion battery in 1991.",
        "the 2019 Nobel Prize in Chemistry went to the inventors of the lithium-ion battery.",
        "the electrons in a wire crawl along, often slower than a snail.",
        "Edison's Pearl Street Station in New York began supplying power in 1882.",
        "your brain runs on about 20 watts, less than many light bulbs.",
        "mAh measures how much charge a battery can hold.",
        "most power grids today use alternating current (AC), which Nikola Tesla championed.",
        "batteries charge best at room temperature.",
        "the screen is often the biggest battery drain on a phone.",
        "a static shock can be thousands of volts, but with a tiny current.",
    )
}
