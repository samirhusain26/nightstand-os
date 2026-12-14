/*
 * RoboEyes © Dennis Hoelscher, FluxGarage, GPL-3.0
 *
 * Java port of FluxGarage RoboEyes for OLED Displays V 1.1.1 (src/FluxGarage_RoboEyes.h),
 * https://github.com/FluxGarage/RoboEyes at tag v1.1.1,
 * commit 5af9325b070714b3af323f85f4055516b114e765.
 * Ported line for line; changes for Java and the Echo are marked "port:" and "added for Echo".
 *
 * Original notice:
 *
 * FluxGarage RoboEyes for OLED Displays V 1.1.1
 * Draws smoothly animated robot eyes on OLED displays, based on the Adafruit GFX
 * library's graphics primitives, such as rounded rectangles and triangles.
 *
 * Copyright (C) 2024-2025 Dennis Hoelscher
 * www.fluxgarage.com
 * www.youtube.com/@FluxGarage
 *
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */

package os.nightstand.app;

import java.util.Random;

// port: every C++ `byte` is an int here, because the Echo's 1280×800 eyes are larger than 255 px.
public class RoboEyes
{

// port: stands in for the Adafruit GFX display; one method per GFX call the original makes.
public interface Surface {
  void clear(int color); // clearDisplay(), filled with the background colour
  void fillRoundRect(float x, float y, float w, float h, float r, int color);
  void fillTriangle(float x0, float y0, float x1, float y1, float x2, float y2, int color);
}

// Display colors
// port: ARGB ints instead of the original monochrome 0 / 1
public int BGCOLOR = 0xFF000000; // background and overlays
public int MAINCOLOR = 0xFFFFFFFF; // drawings

// For mood type switch
public static final int DEFAULT = 0;
public static final int TIRED = 1;
public static final int ANGRY = 2;
public static final int HAPPY = 3;

// For turning things on or off
public static final boolean ON = true;
public static final boolean OFF = false;

// For switch "predefined positions"
public static final int N = 1; // north, top center
public static final int NE = 2; // north-east, top right
public static final int E = 3; // east, middle right
public static final int SE = 4; // south-east, bottom right
public static final int S = 5; // south, bottom center
public static final int SW = 6; // south-west, bottom left
public static final int W = 7; // west, middle left
public static final int NW = 8; // north-west, top left
// for middle center set "DEFAULT"

// Yes, everything is currently still accessible. Be responsible and don't mess things up :)

// Reference to Adafruit display object
public final Surface display;
// port: injected randomness and clock (the clock is the millis passed to update() / drawEyes())
private final Random rnd;
private long now;

// For general setup - screen size and max. frame rate
public int screenWidth = 128; // OLED display width, in pixels
public int screenHeight = 64; // OLED display height, in pixels
public int frameInterval = 20; // default value for 50 frames per second (1000/50 = 20 milliseconds)
public long fpsTimer = 0; // for timing the frames per second

// For controlling mood types and expressions
public boolean tired = false;
public boolean angry = false;
public boolean happy = false;
public boolean curious = false; // if true, draw the outer eye larger when looking left or right
public boolean cyclops = false; // if true, draw only one eye
public boolean eyeL_open = false; // left eye opened or closed?
public boolean eyeR_open = false; // right eye opened or closed?


//*********************************************************************************************
//  Eyes Geometry
//*********************************************************************************************

// EYE LEFT - size and border radius
public int eyeLwidthDefault = 36;
public int eyeLheightDefault = 36;
public int eyeLwidthCurrent = eyeLwidthDefault;
public int eyeLheightCurrent = 1; // start with closed eye, otherwise set to eyeLheightDefault
public int eyeLwidthNext = eyeLwidthDefault;
public int eyeLheightNext = eyeLheightDefault;
public int eyeLheightOffset = 0;
// Border Radius
public int eyeLborderRadiusDefault = 8;
public int eyeLborderRadiusCurrent = eyeLborderRadiusDefault;
public int eyeLborderRadiusNext = eyeLborderRadiusDefault;

// EYE RIGHT - size and border radius
public int eyeRwidthDefault = eyeLwidthDefault;
public int eyeRheightDefault = eyeLheightDefault;
public int eyeRwidthCurrent = eyeRwidthDefault;
public int eyeRheightCurrent = 1; // start with closed eye, otherwise set to eyeRheightDefault
public int eyeRwidthNext = eyeRwidthDefault;
public int eyeRheightNext = eyeRheightDefault;
public int eyeRheightOffset = 0;
// Border Radius
public int eyeRborderRadiusDefault = 8;
public int eyeRborderRadiusCurrent = eyeRborderRadiusDefault;
public int eyeRborderRadiusNext = eyeRborderRadiusDefault;

// EYE LEFT - Coordinates
// port: spaceBetweenDefault is declared further down, so it reads 0 here, as it does in the original
public int eyeLxDefault = ((screenWidth)-(eyeLwidthDefault+this.spaceBetweenDefault+eyeRwidthDefault))/2;
public int eyeLyDefault = ((screenHeight-eyeLheightDefault)/2);
public int eyeLx = eyeLxDefault;
public int eyeLy = eyeLyDefault;
public int eyeLxNext = eyeLx;
public int eyeLyNext = eyeLy;

// EYE RIGHT - Coordinates
public int eyeRxDefault = eyeLx+eyeLwidthCurrent+this.spaceBetweenDefault;
public int eyeRyDefault = eyeLy;
public int eyeRx = eyeRxDefault;
public int eyeRy = eyeRyDefault;
public int eyeRxNext = eyeRx;
public int eyeRyNext = eyeRy;

// BOTH EYES
// Eyelid top size
public int eyelidsHeightMax = eyeLheightDefault/2; // top eyelids max height
public int eyelidsTiredHeight = 0;
public int eyelidsTiredHeightNext = eyelidsTiredHeight;
public int eyelidsAngryHeight = 0;
public int eyelidsAngryHeightNext = eyelidsAngryHeight;
// Bottom happy eyelids offset
public int eyelidsHappyBottomOffsetMax = (eyeLheightDefault/2)+3;
public int eyelidsHappyBottomOffset = 0;
public int eyelidsHappyBottomOffsetNext = 0;
// Space between eyes
public int spaceBetweenDefault = 10;
public int spaceBetweenCurrent = spaceBetweenDefault;
public int spaceBetweenNext = 10;


//*********************************************************************************************
//  Macro Animations
//*********************************************************************************************

// Animation - horizontal flicker/shiver
public boolean hFlicker = false;
public boolean hFlickerAlternate = false;
public int hFlickerAmplitude = 2;

// Animation - vertical flicker/shiver
public boolean vFlicker = false;
public boolean vFlickerAlternate = false;
public int vFlickerAmplitude = 10;

// Animation - auto blinking
public boolean autoblinker = false; // activate auto blink animation
public int blinkInterval = 1; // basic interval between each blink in full seconds
public int blinkIntervalVariation = 4; // interval variaton range in full seconds, random number inside of given range will be add to the basic blinkInterval, set to 0 for no variation
public long blinktimer = 0; // for organising eyeblink timing

// Animation - idle mode: eyes looking in random directions
public boolean idle = false;
public int idleInterval = 1; // basic interval between each eye repositioning in full seconds
public int idleIntervalVariation = 3; // interval variaton range in full seconds, random number inside of given range will be add to the basic idleInterval, set to 0 for no variation
public long idleAnimationTimer = 0; // for organising eyeblink timing

// Animation - eyes confused: eyes shaking left and right
public boolean confused = false;
public long confusedAnimationTimer = 0;
public int confusedAnimationDuration = 500;
public boolean confusedToggle = true;

// Animation - eyes laughing: eyes shaking up and down
public boolean laugh = false;
public long laughAnimationTimer = 0;
public int laughAnimationDuration = 500;
public boolean laughToggle = true;

// Animation - sweat on the forehead
public boolean sweat = false;
public int sweatBorderradius = 3;

// Sweat drop 1
public int sweat1XPosInitial = 2;
public int sweat1XPos;
public float sweat1YPos = 2;
public int sweat1YPosMax;
public float sweat1Height = 2;
public float sweat1Width = 1;

// Sweat drop 2
public int sweat2XPosInitial = 2;
public int sweat2XPos;
public float sweat2YPos = 2;
public int sweat2YPosMax;
public float sweat2Height = 2;
public float sweat2Width = 1;

// Sweat drop 3
public int sweat3XPosInitial = 2;
public int sweat3XPos;
public float sweat3YPos = 2;
public int sweat3YPosMax;
public float sweat3Height = 2;
public float sweat3Width = 1;

// added for Echo: sunrise opening (1 = fully open, 0 = thin slit) and the music bop
public float openAmount = 1f;
public float bop = 0f;
public static final int SLIT = 6; // slit height in px at openAmount 0; tune on device


//*********************************************************************************************
//  GENERAL METHODS
//*********************************************************************************************

public RoboEyes(Surface disp, Random random) { display = disp; rnd = random; }

// Startup RoboEyes with defined screen-width, screen-height and max. frames per second
public void begin(int width, int height, int frameRate) {
	screenWidth = width; // OLED display width, in pixels
	screenHeight = height; // OLED display height, in pixels
  display.clear(BGCOLOR); // clear the display buffer
  // port: display->display() (show empty screen) is the host view's job
  eyeLheightCurrent = 1; // start with closed eyes
  eyeRheightCurrent = 1; // start with closed eyes
  setFramerate(frameRate); // calculate frame interval based on defined frameRate
}

public void update(long millis){
  // Limit drawing updates to defined max framerate
  if(millis-fpsTimer >= frameInterval){
    drawEyes(millis);
    fpsTimer = millis;
  }
}

// port: Arduino millis(), fed by update() / drawEyes()
private long millis() {
  return now;
}

// port: Arduino random(howbig) returns 0..howbig-1, and 0 when howbig is 0
private int random(int howbig) {
  return howbig <= 0 ? 0 : rnd.nextInt(howbig);
}


//*********************************************************************************************
//  SETTERS METHODS
//*********************************************************************************************

// Calculate frame interval based on defined frameRate
public void setFramerate(int fps){
  frameInterval = 1000/fps;
}

// Set color values
public void setDisplayColors(int background, int main) {
  BGCOLOR = background; // background and overlays, choose 0 for monochrome displays and 0x00 for grayscale displays such as SSD1322
  MAINCOLOR = main; // drawings, choose 1 for monochrome displays and 0x0F for grayscale displays such as SSD1322 (0x0F = maximum brightness)
}

// added for Echo: ARGB mood background and eye colour
public void setColors(int bg, int eyes) {
  setDisplayColors(bg, eyes);
}

// added for Echo: 1 = fully open, 0 = thin slit; scales the drawn eye height only
public void setOpenAmount(float amount) {
  openAmount = Math.max(0f, Math.min(1f, amount));
}

// added for Echo: vertical offset in px applied to the drawn eyes only
public void setBop(float offsetPx) {
  bop = offsetPx;
}

public void setWidth(int leftEye, int rightEye) {
	eyeLwidthNext = leftEye;
	eyeRwidthNext = rightEye;
  eyeLwidthDefault = leftEye;
  eyeRwidthDefault = rightEye;
}

public void setHeight(int leftEye, int rightEye) {
	eyeLheightNext = leftEye;
	eyeRheightNext = rightEye;
  eyeLheightDefault = leftEye;
  eyeRheightDefault = rightEye;
}

// Set border radius for left and right eye
public void setBorderradius(int leftEye, int rightEye) {
	eyeLborderRadiusNext = leftEye;
	eyeRborderRadiusNext = rightEye;
  eyeLborderRadiusDefault = leftEye;
  eyeRborderRadiusDefault = rightEye;
}

// Set space between the eyes, can also be negative
public void setSpacebetween(int space) {
  spaceBetweenNext = space;
  spaceBetweenDefault = space;
}

// Set mood expression
public void setMood(int mood)
  {
    switch (mood)
    {
    case TIRED:
      tired=true;
      angry=false;
      happy=false;
      break;
    case ANGRY:
      tired=false;
      angry=true;
      happy=false;
      break;
    case HAPPY:
      tired=false;
      angry=false;
      happy=true;
      break;
    default:
      tired=false;
      angry=false;
      happy=false;
      break;
    }
  }

// Set predefined position
public void setPosition(int position)
  {
    switch (position)
    {
    case N:
      // North, top center
      eyeLxNext = getScreenConstraint_X()/2;
      eyeLyNext = 0;
      break;
    case NE:
      // North-east, top right
      eyeLxNext = getScreenConstraint_X();
      eyeLyNext = 0;
      break;
    case E:
      // East, middle right
      eyeLxNext = getScreenConstraint_X();
      eyeLyNext = getScreenConstraint_Y()/2;
      break;
    case SE:
      // South-east, bottom right
      eyeLxNext = getScreenConstraint_X();
      eyeLyNext = getScreenConstraint_Y();
      break;
    case S:
      // South, bottom center
      eyeLxNext = getScreenConstraint_X()/2;
      eyeLyNext = getScreenConstraint_Y();
      break;
    case SW:
      // South-west, bottom left
      eyeLxNext = 0;
      eyeLyNext = getScreenConstraint_Y();
      break;
    case W:
      // West, middle left
      eyeLxNext = 0;
      eyeLyNext = getScreenConstraint_Y()/2;
      break;
    case NW:
      // North-west, top left
      eyeLxNext = 0;
      eyeLyNext = 0;
      break;
    default:
      // Middle center
      eyeLxNext = getScreenConstraint_X()/2;
      eyeLyNext = getScreenConstraint_Y()/2;
      break;
    }
  }

// Set automated eye blinking, minimal blink interval in full seconds and blink interval variation range in full seconds
public void setAutoblinker(boolean active, int interval, int variation){
  autoblinker = active;
  blinkInterval = interval;
  blinkIntervalVariation = variation;
}
public void setAutoblinker(boolean active){
  autoblinker = active;
}

// Set idle mode - automated eye repositioning, minimal time interval in full seconds and time interval variation range in full seconds
public void setIdleMode(boolean active, int interval, int variation){
  idle = active;
  idleInterval = interval;
  idleIntervalVariation = variation;
}
public void setIdleMode(boolean active) {
  idle = active;
}

// Set curious mode - the respectively outer eye gets larger when looking left or right
public void setCuriosity(boolean curiousBit) {
  curious = curiousBit;
}

// Set cyclops mode - show only one eye
public void setCyclops(boolean cyclopsBit) {
  cyclops = cyclopsBit;
}

// Set horizontal flickering (displacing eyes left/right)
public void setHFlicker (boolean flickerBit, int Amplitude) {
  hFlicker = flickerBit; // turn flicker on or off
  hFlickerAmplitude = Amplitude; // define amplitude of flickering in pixels
}
public void setHFlicker (boolean flickerBit) {
  hFlicker = flickerBit; // turn flicker on or off
}

// Set vertical flickering (displacing eyes up/down)
public void setVFlicker (boolean flickerBit, int Amplitude) {
  vFlicker = flickerBit; // turn flicker on or off
  vFlickerAmplitude = Amplitude; // define amplitude of flickering in pixels
}
public void setVFlicker (boolean flickerBit) {
  vFlicker = flickerBit; // turn flicker on or off
}

public void setSweat (boolean sweatBit) {
  sweat = sweatBit; // turn sweat on or off
}


//*********************************************************************************************
//  GETTERS METHODS
//*********************************************************************************************

// Returns the max x position for left eye
public int getScreenConstraint_X(){
  return screenWidth-eyeLwidthCurrent-spaceBetweenCurrent-eyeRwidthCurrent;
}

// Returns the max y position for left eye
public int getScreenConstraint_Y(){
 return screenHeight-eyeLheightDefault; // using default height here, because height will vary when blinking and in curious mode
}


//*********************************************************************************************
//  BASIC ANIMATION METHODS
//*********************************************************************************************

// BLINKING FOR BOTH EYES AT ONCE
// Close both eyes
public void close() {
	eyeLheightNext = 1; // closing left eye
  eyeRheightNext = 1; // closing right eye
  eyeL_open = false; // left eye not opened (=closed)
	eyeR_open = false; // right eye not opened (=closed)
}

// Open both eyes
public void open() {
  eyeL_open = true; // left eye opened - if true, drawEyes() will take care of opening eyes again
	eyeR_open = true; // right eye opened
}

// Trigger eyeblink animation
public void blink() {
  close();
  open();
}

// BLINKING FOR SINGLE EYES, CONTROL EACH EYE SEPARATELY
// Close eye(s)
public void close(boolean left, boolean right) {
  if(left){
    eyeLheightNext = 1; // blinking left eye
    eyeL_open = false; // left eye not opened (=closed)
  }
  if(right){
      eyeRheightNext = 1; // blinking right eye
      eyeR_open = false; // right eye not opened (=closed)
  }
}

// Open eye(s)
public void open(boolean left, boolean right) {
  if(left){
    eyeL_open = true; // left eye opened - if true, drawEyes() will take care of opening eyes again
  }
  if(right){
    eyeR_open = true; // right eye opened
  }
}

// Trigger eyeblink(s) animation
public void blink(boolean left, boolean right) {
  close(left, right);
  open(left, right);
}


//*********************************************************************************************
//  MACRO ANIMATION METHODS
//*********************************************************************************************

// Play confused animation - one shot animation of eyes shaking left and right
public void anim_confused() {
	confused = true;
}

// Play laugh animation - one shot animation of eyes shaking up and down
public void anim_laugh() {
  laugh = true;
}

//*********************************************************************************************
//  PRE-CALCULATIONS AND ACTUAL DRAWINGS
//*********************************************************************************************

public void drawEyes(long millis){
  now = millis; // port: injected clock

  //// PRE-CALCULATIONS - EYE SIZES AND VALUES FOR ANIMATION TWEENINGS ////

  // Vertical size offset for larger eyes when looking left or right (curious gaze)
  if(curious){
    if(eyeLxNext<=10){eyeLheightOffset=8;}
    else if (eyeLxNext>=(getScreenConstraint_X()-10) && cyclops){eyeLheightOffset=8;}
    else{eyeLheightOffset=0;} // left eye
    if(eyeRxNext>=screenWidth-eyeRwidthCurrent-10){eyeRheightOffset=8;}
    else{eyeRheightOffset=0;} // right eye
  } else {
    eyeLheightOffset=0; // reset height offset for left eye
    eyeRheightOffset=0; // reset height offset for right eye
  }

  // Left eye height
  eyeLheightCurrent = (eyeLheightCurrent + eyeLheightNext + eyeLheightOffset)/2;
  eyeLy+= ((eyeLheightDefault-eyeLheightCurrent)/2); // vertical centering of eye when closing
  eyeLy-= eyeLheightOffset/2;
  // Right eye height
  eyeRheightCurrent = (eyeRheightCurrent + eyeRheightNext + eyeRheightOffset)/2;
  eyeRy+= (eyeRheightDefault-eyeRheightCurrent)/2; // vertical centering of eye when closing
  eyeRy-= eyeRheightOffset/2;


  // Open eyes again after closing them
	if(eyeL_open){
  	if(eyeLheightCurrent <= 1 + eyeLheightOffset){eyeLheightNext = eyeLheightDefault;}
  }
  if(eyeR_open){
  	if(eyeRheightCurrent <= 1 + eyeRheightOffset){eyeRheightNext = eyeRheightDefault;}
  }

  // Left eye width
  eyeLwidthCurrent = (eyeLwidthCurrent + eyeLwidthNext)/2;
  // Right eye width
  eyeRwidthCurrent = (eyeRwidthCurrent + eyeRwidthNext)/2;


  // Space between eyes
  spaceBetweenCurrent = (spaceBetweenCurrent + spaceBetweenNext)/2;

  // Left eye coordinates
  eyeLx = (eyeLx + eyeLxNext)/2;
  eyeLy = (eyeLy + eyeLyNext)/2;
  // Right eye coordinates
  eyeRxNext = eyeLxNext+eyeLwidthCurrent+spaceBetweenCurrent; // right eye's x position depends on left eyes position + the space between
  eyeRyNext = eyeLyNext; // right eye's y position should be the same as for the left eye
  eyeRx = (eyeRx + eyeRxNext)/2;
  eyeRy = (eyeRy + eyeRyNext)/2;

  // Left eye border radius
  eyeLborderRadiusCurrent = (eyeLborderRadiusCurrent + eyeLborderRadiusNext)/2;
  // Right eye border radius
  eyeRborderRadiusCurrent = (eyeRborderRadiusCurrent + eyeRborderRadiusNext)/2;


  //// APPLYING MACRO ANIMATIONS ////

	if(autoblinker){
		if(millis() >= blinktimer){
		blink();
		blinktimer = millis()+(blinkInterval*1000)+(random(blinkIntervalVariation)*1000); // calculate next time for blinking
		}
	}

  // Laughing - eyes shaking up and down for the duration defined by laughAnimationDuration (default = 500ms)
  if(laugh){
    if(laughToggle){
      setVFlicker(true, 5);
      laughAnimationTimer = millis();
      laughToggle = false;
    } else if(millis() >= laughAnimationTimer+laughAnimationDuration){
      setVFlicker(false, 0);
      laughToggle = true;
      laugh=false;
    }
  }

  // Confused - eyes shaking left and right for the duration defined by confusedAnimationDuration (default = 500ms)
  if(confused){
    if(confusedToggle){
      setHFlicker(true, 20);
      confusedAnimationTimer = millis();
      confusedToggle = false;
    } else if(millis() >= confusedAnimationTimer+confusedAnimationDuration){
      setHFlicker(false, 0);
      confusedToggle = true;
      confused=false;
    }
  }

  // Idle - eyes moving to random positions on screen
  if(idle){
    if(millis() >= idleAnimationTimer){
      eyeLxNext = random(getScreenConstraint_X());
      eyeLyNext = random(getScreenConstraint_Y());
      idleAnimationTimer = millis()+(idleInterval*1000)+(random(idleIntervalVariation)*1000); // calculate next time for eyes repositioning
    }
  }

  // Adding offsets for horizontal flickering/shivering
  if(hFlicker){
    if(hFlickerAlternate) {
      eyeLx += hFlickerAmplitude;
      eyeRx += hFlickerAmplitude;
    } else {
      eyeLx -= hFlickerAmplitude;
      eyeRx -= hFlickerAmplitude;
    }
    hFlickerAlternate = !hFlickerAlternate;
  }

  // Adding offsets for horizontal flickering/shivering
  if(vFlicker){
    if(vFlickerAlternate) {
      eyeLy += vFlickerAmplitude;
      eyeRy += vFlickerAmplitude;
    } else {
      eyeLy -= vFlickerAmplitude;
      eyeRy -= vFlickerAmplitude;
    }
    vFlickerAlternate = !vFlickerAlternate;
  }

  // Cyclops mode, set second eye's size and space between to 0
  if(cyclops){
    eyeRwidthCurrent = 0;
    eyeRheightCurrent = 0;
    spaceBetweenCurrent = 0;
  }

  // added for Echo: open amount and bop change this frame's drawing only; the tween state is restored below
  int echoLy = eyeLy, echoRy = eyeRy, echoLheight = eyeLheightCurrent, echoRheight = eyeRheightCurrent;
  eyeLheightCurrent = Math.max(Math.min(echoLheight, SLIT), Math.round(echoLheight * openAmount));
  eyeRheightCurrent = Math.max(Math.min(echoRheight, SLIT), Math.round(echoRheight * openAmount));
  eyeLy += (echoLheight - eyeLheightCurrent) / 2 + Math.round(bop);
  eyeRy += (echoRheight - eyeRheightCurrent) / 2 + Math.round(bop);

  //// ACTUAL DRAWINGS ////

  display.clear(BGCOLOR); // start with a blank screen

  // Draw basic eye rectangles
  display.fillRoundRect(eyeLx, eyeLy, eyeLwidthCurrent, eyeLheightCurrent, eyeLborderRadiusCurrent, MAINCOLOR); // left eye
  if (!cyclops){
    display.fillRoundRect(eyeRx, eyeRy, eyeRwidthCurrent, eyeRheightCurrent, eyeRborderRadiusCurrent, MAINCOLOR); // right eye
  }

  // Prepare mood type transitions
  if (tired){eyelidsTiredHeightNext = eyeLheightCurrent/2; eyelidsAngryHeightNext = 0;} else{eyelidsTiredHeightNext = 0;}
  if (angry){eyelidsAngryHeightNext = eyeLheightCurrent/2; eyelidsTiredHeightNext = 0;} else{eyelidsAngryHeightNext = 0;}
  if (happy){eyelidsHappyBottomOffsetNext = eyeLheightCurrent/2;} else{eyelidsHappyBottomOffsetNext = 0;}

  // Draw tired top eyelids
    eyelidsTiredHeight = (eyelidsTiredHeight + eyelidsTiredHeightNext)/2;
    if (!cyclops){
      display.fillTriangle(eyeLx, eyeLy-1, eyeLx+eyeLwidthCurrent, eyeLy-1, eyeLx, eyeLy+eyelidsTiredHeight-1, BGCOLOR); // left eye
      display.fillTriangle(eyeRx, eyeRy-1, eyeRx+eyeRwidthCurrent, eyeRy-1, eyeRx+eyeRwidthCurrent, eyeRy+eyelidsTiredHeight-1, BGCOLOR); // right eye
    } else {
      // Cyclops tired eyelids
      display.fillTriangle(eyeLx, eyeLy-1, eyeLx+(eyeLwidthCurrent/2), eyeLy-1, eyeLx, eyeLy+eyelidsTiredHeight-1, BGCOLOR); // left eyelid half
      display.fillTriangle(eyeLx+(eyeLwidthCurrent/2), eyeLy-1, eyeLx+eyeLwidthCurrent, eyeLy-1, eyeLx+eyeLwidthCurrent, eyeLy+eyelidsTiredHeight-1, BGCOLOR); // right eyelid half
    }

  // Draw angry top eyelids
    eyelidsAngryHeight = (eyelidsAngryHeight + eyelidsAngryHeightNext)/2;
    if (!cyclops){
      display.fillTriangle(eyeLx, eyeLy-1, eyeLx+eyeLwidthCurrent, eyeLy-1, eyeLx+eyeLwidthCurrent, eyeLy+eyelidsAngryHeight-1, BGCOLOR); // left eye
      display.fillTriangle(eyeRx, eyeRy-1, eyeRx+eyeRwidthCurrent, eyeRy-1, eyeRx, eyeRy+eyelidsAngryHeight-1, BGCOLOR); // right eye
    } else {
      // Cyclops angry eyelids
      display.fillTriangle(eyeLx, eyeLy-1, eyeLx+(eyeLwidthCurrent/2), eyeLy-1, eyeLx+(eyeLwidthCurrent/2), eyeLy+eyelidsAngryHeight-1, BGCOLOR); // left eyelid half
      display.fillTriangle(eyeLx+(eyeLwidthCurrent/2), eyeLy-1, eyeLx+eyeLwidthCurrent, eyeLy-1, eyeLx+(eyeLwidthCurrent/2), eyeLy+eyelidsAngryHeight-1, BGCOLOR); // right eyelid half
    }

  // Draw happy bottom eyelids
    eyelidsHappyBottomOffset = (eyelidsHappyBottomOffset + eyelidsHappyBottomOffsetNext)/2;
    display.fillRoundRect(eyeLx-1, (eyeLy+eyeLheightCurrent)-eyelidsHappyBottomOffset+1, eyeLwidthCurrent+2, eyeLheightDefault, eyeLborderRadiusCurrent, BGCOLOR); // left eye
    if (!cyclops){
      display.fillRoundRect(eyeRx-1, (eyeRy+eyeRheightCurrent)-eyelidsHappyBottomOffset+1, eyeRwidthCurrent+2, eyeRheightDefault, eyeRborderRadiusCurrent, BGCOLOR); // right eye
    }

  // Add sweat drops
    if (sweat){
      // Sweat drop 1 -> left corner
      if(sweat1YPos <= sweat1YPosMax){sweat1YPos+=0.5f;} // vertical movement from initial to max
      else {sweat1XPosInitial = random(30); sweat1YPos = 2; sweat1YPosMax = (random(10)+10); sweat1Width = 1; sweat1Height = 2;} // if max vertical position is reached: reset all values for next drop
      if(sweat1YPos <= sweat1YPosMax/2){sweat1Width+=0.5f; sweat1Height+=0.5f;} // shape grows in first half of animation ...
      else {sweat1Width-=0.1f; sweat1Height-=0.5f;} // ... and shrinks in second half of animation
      sweat1XPos = (int) (sweat1XPosInitial-(sweat1Width/2)); // keep the growing shape centered to initial x position
      display.fillRoundRect(sweat1XPos, sweat1YPos, sweat1Width, sweat1Height, sweatBorderradius, MAINCOLOR); // draw sweat drop


      // Sweat drop 2 -> center area
      if(sweat2YPos <= sweat2YPosMax){sweat2YPos+=0.5f;} // vertical movement from initial to max
      else {sweat2XPosInitial = random((screenWidth-60))+30; sweat2YPos = 2; sweat2YPosMax = (random(10)+10); sweat2Width = 1; sweat2Height = 2;} // if max vertical position is reached: reset all values for next drop
      if(sweat2YPos <= sweat2YPosMax/2){sweat2Width+=0.5f; sweat2Height+=0.5f;} // shape grows in first half of animation ...
      else {sweat2Width-=0.1f; sweat2Height-=0.5f;} // ... and shrinks in second half of animation
      sweat2XPos = (int) (sweat2XPosInitial-(sweat2Width/2)); // keep the growing shape centered to initial x position
      display.fillRoundRect(sweat2XPos, sweat2YPos, sweat2Width, sweat2Height, sweatBorderradius, MAINCOLOR); // draw sweat drop


      // Sweat drop 3 -> right corner
      if(sweat3YPos <= sweat3YPosMax){sweat3YPos+=0.5f;} // vertical movement from initial to max
      else {sweat3XPosInitial = (screenWidth-30)+(random(30)); sweat3YPos = 2; sweat3YPosMax = (random(10)+10); sweat3Width = 1; sweat3Height = 2;} // if max vertical position is reached: reset all values for next drop
      if(sweat3YPos <= sweat3YPosMax/2){sweat3Width+=0.5f; sweat3Height+=0.5f;} // shape grows in first half of animation ...
      else {sweat3Width-=0.1f; sweat3Height-=0.5f;} // ... and shrinks in second half of animation
      sweat3XPos = (int) (sweat3XPosInitial-(sweat3Width/2)); // keep the growing shape centered to initial x position
      display.fillRoundRect(sweat3XPos, sweat3YPos, sweat3Width, sweat3Height, sweatBorderradius, MAINCOLOR); // draw sweat drop
    }

  // port: display->display() (show drawings on display) is the host view's job

  // added for Echo: restore the tween state changed above for this frame's drawing
  eyeLy = echoLy; eyeRy = echoRy; eyeLheightCurrent = echoLheight; eyeRheightCurrent = echoRheight;

} // end of drawEyes method


} // end of class roboEyes
